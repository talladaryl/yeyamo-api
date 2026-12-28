package com.yeyamo_mobile.api.auth_service.service;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.yeyamo_mobile.api.auth_service.dto.AccountDeletionConfirmResponse;
import com.yeyamo_mobile.api.auth_service.enums.UserStatus;
import com.yeyamo_mobile.api.auth_service.exception.ApiException;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;
import com.yeyamo_mobile.api.auth_service.security.AntiBotAction;
import com.yeyamo_mobile.api.auth_service.security.AntiBotVerifier;

/**
 * La suppression de compte demandee depuis le WEB (AP 4.2).
 *
 * <p><strong>Pourquoi elle existe.</strong> Google Play exige, depuis 2023,
 * qu'on puisse demander la suppression de son compte SANS installer
 * l'application : un examinateur, ou quelqu'un qui a desinstalle YeYamo, doit
 * pouvoir le faire depuis un navigateur. L'ecran \u00ab Supprimer le compte \u00bb du
 * mobile ne suffit donc pas, et son parcours est authentifie -- il part du compte
 * connecte.</p>
 *
 * <p><strong>Le meme parcours, une autre preuve.</strong> Le resultat est
 * identique a celui de l'ecran : {@link AccountDeletionService#scheduleDeletion}
 * est appelee, donc meme passage en {@code PENDING_DELETION}, meme delai de
 * grace, meme revocation des sessions, meme evenement
 * {@code user.deletion_requested}. Ce qui change est la preuve de possession :
 * ici, un code envoye a l'adresse, verifie par {@link OtpService}.</p>
 *
 * <p><strong>Pourquoi OtpService et pas la table des codes.</strong> La table
 * {@code account_deletion_codes} est indexee par identifiant de COMPTE, ce qui
 * suppose de savoir que le compte existe -- et donc de le reveler. {@code OtpService}
 * est indexe par adresse, dans Redis, avec un comptage de tentatives ATOMIQUE
 * (un script Lua, {@code INCR} puis comparaison) : exactement ce qu'il faut sur
 * une route publique ou six chiffres se devinent en un million d'essais. C'est
 * aussi le mecanisme du mot de passe oublie, qui est deja public.</p>
 *
 * <p><strong>Elle est ETEINTE par defaut.</strong>
 * {@code yeyamo.account-deletion.web-enabled} vaut {@code false}. Livrer une
 * route publique et destructrice avant que la page web existe serait de la
 * surface d'attaque sans contrepartie. Eteinte, elle rend 404 et non 403 : rien
 * n'indique qu'il y a quelque chose a cet endroit. C'est le meme principe que
 * {@code PAYMENTS_ENABLED=false}.</p>
 */
@Service
public class WebAccountDeletionService {

    private static final Logger log = LoggerFactory.getLogger(WebAccountDeletionService.class);

    /** Le sujet du code, pour {@link OtpService}. Distinct de la verification d'adresse. */
    static final String PURPOSE = "account-deletion-web";

    private final UserRepository users;
    private final OtpService otp;
    private final EmailService emails;
    private final AntiBotVerifier antiBot;
    private final AccountDeletionService deletion;
    private final boolean enabled;

    public WebAccountDeletionService(UserRepository users, OtpService otp, EmailService emails,
            AntiBotVerifier antiBot, AccountDeletionService deletion,
            @Value("${yeyamo.account-deletion.web-enabled:false}") boolean enabled) {
        this.users = users;
        this.otp = otp;
        this.emails = emails;
        this.antiBot = antiBot;
        this.deletion = deletion;
        this.enabled = enabled;
    }

    /**
     * Envoie un code a cette adresse -- s'il y a quelque chose a supprimer.
     *
     * <p><strong>La reponse est TOUJOURS la meme.</strong> Adresse inconnue,
     * compte partenaire, compte deja en attente de suppression : rien ne sort, et
     * l'appelant recoit 202 dans tous les cas. C'est la regle de
     * {@code AuthService.requestPasswordReset}, qui rend egalement sans rien dire
     * quand l'adresse est inconnue -- sans quoi cette page devient un oracle qui
     * dit \u00ab cette adresse a un compte YeYamo \u00bb a qui veut l'interroger.</p>
     *
     * <p>Le refus d'un compte partenaire est silencieux pour la meme raison : le
     * distinguer dirait \u00ab cette adresse est celle d'un partenaire \u00bb. La page web
     * porte la consigne a leur intention, en clair, pour tout le monde.</p>
     */
    public void requestCode(String email, String turnstileToken, String clientIp) {
        assertEnabled();
        // L'anti-robot d'abord, AVANT toute lecture en base : sinon la seule
        // difference de temps de reponse entre une adresse connue et une inconnue
        // reste mesurable.
        antiBot.verify(turnstileToken, AntiBotAction.DELETE_ACCOUNT, clientIp);

        Optional<User> found = lookup(email);
        if (found.isEmpty()) {
            log.info("event=WEB_DELETION_CODE_SKIPPED reason=NO_MATCH");
            return;
        }
        User user = found.get();

        String code = otp.generate(PURPOSE, user.getEmail());
        emails.sendAccountDeletionCode(user.getEmail(), code, otp.expirationMinutes());
        log.info("event=WEB_DELETION_CODE_SENT userId={}", user.getId());
    }

    /**
     * Verifie le code, puis declenche exactement le parcours de l'ecran mobile.
     *
     * <p><strong>Aucune divulgation ici non plus.</strong> Une adresse sans compte
     * n'a jamais recu de code : {@link OtpService#verify} echoue alors avec la
     * MEME erreur qu'un code faux, puisqu'il n'y a rien a comparer. Le controle de
     * l'adresse vient donc APRES la verification du code, jamais avant.</p>
     */
    public AccountDeletionConfirmResponse confirm(String email, String code, String correlationId) {
        assertEnabled();
        String normalized = normalize(email);

        /*
         * `verify` leve OTP_INVALID ou OTP_MAX_ATTEMPTS. Les deux sont identiques
         * pour une adresse connue et une inconnue : c'est voulu, et c'est pourquoi
         * on ne cherche PAS le compte avant.
         */
        otp.verify(PURPOSE, normalized, code);

        User user = lookup(normalized).orElseThrow(() -> new ApiException("OTP_INVALID",
                "Ce code n'est pas valide.", HttpStatus.BAD_REQUEST));

        return deletion.scheduleDeletion(user, "web", correlationId);
    }

    /**
     * Le compte derriere cette adresse, s'il est supprimable par ce parcours.
     *
     * <p>Vide dans les trois cas qui doivent rester indiscernables : adresse
     * inconnue, compte partenaire, compte deja parti.</p>
     */
    private Optional<User> lookup(String email) {
        String normalized = normalize(email);
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        return users.findByEmail(normalized)
                .filter(user -> user.getStatus() != UserStatus.DELETED)
                .filter(user -> {
                    try {
                        deletion.assertNotPartner(user);
                        return true;
                    } catch (ApiException refused) {
                        // Silencieux, a dessein : voir le commentaire de requestCode.
                        log.info("event=WEB_DELETION_REFUSED reason=PARTNER userId={}", user.getId());
                        return false;
                    }
                });
    }

    private void assertEnabled() {
        if (!enabled) {
            /*
             * 404 et non 403 : une route eteinte ne doit pas se signaler. Le
             * message est celui d'une adresse inexistante.
             */
            throw new ApiException("NOT_FOUND", "Ressource introuvable", HttpStatus.NOT_FOUND);
        }
    }

    private static String normalize(String email) {
        return email == null ? "" : email.trim().toLowerCase(java.util.Locale.ROOT);
    }

    /** Pour les tests : l'etat du drapeau, sans demarrer un contexte. */
    boolean isEnabled() {
        return enabled;
    }
}

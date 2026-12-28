package com.yeyamo_mobile.api.auth_service.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.auth_service.dto.AccountDeletionConfirmRequest;
import com.yeyamo_mobile.api.auth_service.dto.AccountDeletionConfirmResponse;
import com.yeyamo_mobile.api.auth_service.dto.AccountDeletionRequestResponse;
import com.yeyamo_mobile.api.auth_service.enums.AccountType;
import com.yeyamo_mobile.api.auth_service.enums.Roles;
import com.yeyamo_mobile.api.auth_service.event.AuthEventOutbox;
import com.yeyamo_mobile.api.auth_service.enums.UserStatus;
import com.yeyamo_mobile.api.auth_service.exception.ApiException;
import com.yeyamo_mobile.api.auth_service.exception.PendingDeletionException;
import com.yeyamo_mobile.api.auth_service.models.AccountDeletionCode;
import com.yeyamo_mobile.api.auth_service.models.AccountReactivationToken;
import com.yeyamo_mobile.api.auth_service.models.User;
import com.yeyamo_mobile.api.auth_service.repository.AccountDeletionCodeRepository;
import com.yeyamo_mobile.api.auth_service.repository.AccountReactivationTokenRepository;
import com.yeyamo_mobile.api.auth_service.repository.OAuthAccountRepository;
import com.yeyamo_mobile.api.auth_service.repository.UserRepository;

/**
 * La suppression de compte, de la demande à l'effacement.
 *
 * <p>Quatre gestes, dans cet ordre : demander un code, le confirmer (le compte
 * est alors désactivé et une échéance est posée), réactiver pendant le délai,
 * et effacer à l'échéance. Chacun est idempotent ou explicitement refusé ;
 * aucun ne détruit quoi que ce soit avant l'échéance.</p>
 *
 * <p>Le code est stocké haché (SHA-256, comme {@link OtpService} le fait dans
 * Redis) et n'existe en clair qu'entre sa génération et son envoi. Il n'est
 * jamais journalisé, et l'adresse de destination ne l'est que masquée, par
 * {@code EmailService}.</p>
 */
@Service
public class AccountDeletionService {
    private static final Logger log = LoggerFactory.getLogger(AccountDeletionService.class);
    /** Domaine réservé par la RFC 2606 : aucune adresse n'y est délivrable. */
    private static final String DELETED_EMAIL_DOMAIN = "@deleted.invalid";

    private final UserRepository users;
    private final AccountDeletionCodeRepository codes;
    private final AccountReactivationTokenRepository reactivationTokens;
    private final OAuthAccountRepository oAuthAccounts;
    private final RefreshTokenService refreshTokens;
    private final EmailService emails;
    private final AuthEventOutbox events;
    private final AccountDeletionProperties properties;
    private final SecureRandom random = new SecureRandom();

    public AccountDeletionService(UserRepository users, AccountDeletionCodeRepository codes,
            AccountReactivationTokenRepository reactivationTokens, OAuthAccountRepository oAuthAccounts,
            RefreshTokenService refreshTokens, EmailService emails, AuthEventOutbox events,
            AccountDeletionProperties properties) {
        this.users = users;
        this.codes = codes;
        this.reactivationTokens = reactivationTokens;
        this.oAuthAccounts = oAuthAccounts;
        this.refreshTokens = refreshTokens;
        this.emails = emails;
        this.events = events;
        this.properties = properties;
    }

    // ---- 1. Demander le code ---------------------------------------------

    /**
     * Génère un code et l'envoie par e-mail, y compris à un compte Google sans
     * mot de passe : l'adresse est toujours connue, c'est elle qui sert de
     * preuve de possession.
     */
    @Transactional
    public AccountDeletionRequestResponse requestCode(User account) {
        User user = reload(account);
        assertNotPartner(user);
        if (user.getEmail() == null || user.getEmail().isBlank()) {
            throw new ApiException("EMAIL_REQUIRED",
                    "Une adresse e-mail est nécessaire pour supprimer ce compte.", HttpStatus.BAD_REQUEST);
        }

        Optional<AccountDeletionCode> existing = codes.findById(user.getId());
        if (existing.isPresent()) {
            AccountDeletionCode current = existing.get();
            Instant resendAt = current.resendAvailableAt(properties.resendDelay());
            if (resendAt.isAfter(Instant.now())) {
                throw new ApiException("DELETION_CODE_RESEND_TOO_SOON",
                        "Patientez avant de demander un nouveau code.", HttpStatus.TOO_MANY_REQUESTS);
            }
            if (current.sendQuotaReached(properties.sendWindow(), properties.maxSendsPerWindow())) {
                throw new ApiException("DELETION_REQUEST_RATE_LIMITED",
                        "Trop de demandes. Réessayez dans une heure.", HttpStatus.TOO_MANY_REQUESTS);
            }
        }

        String code = String.format("%06d", random.nextInt(1_000_000));
        AccountDeletionCode row = existing
                .map(current -> {
                    // Réécriture de la même ligne : le code précédent devient
                    // inutilisable sans qu'aucun historique de codes subsiste.
                    current.renew(hash(code), properties.codeTtl(), properties.sendWindow());
                    return current;
                })
                .orElseGet(() -> AccountDeletionCode.first(user.getId(), hash(code), properties.codeTtl()));
        codes.save(row);

        emails.sendAccountDeletionCode(user.getEmail(), code, properties.codeTtlMinutes());
        log.info("event=ACCOUNT_DELETION_CODE_SENT userId={} sentCount={}", user.getId(), row.getSentCount());

        return new AccountDeletionRequestResponse(row.getExpiresAt(),
                row.resendAvailableAt(properties.resendDelay()));
    }

    // ---- 2. Confirmer -----------------------------------------------------

    /**
     * Vérifie le code, désactive le compte et pose l'échéance.
     *
     * <p>Rien n'est détruit : les publications, le profil et les messages sont
     * seulement rendus invisibles, par les consommateurs de
     * {@code user.deletion_requested}. Les sessions, elles, disparaissent tout
     * de suite.</p>
     */
    @Transactional
    public AccountDeletionConfirmResponse confirm(User account, AccountDeletionConfirmRequest request,
            String correlationId) {
        User user = reload(account);
        assertNotPartner(user);

        // Déjà confirmé : on rend la même échéance plutôt qu'une erreur, pour
        // qu'un second envoi du formulaire n'affiche pas un échec.
        if (user.getStatus() == UserStatus.PENDING_DELETION && user.getDeletionScheduledAt() != null) {
            return new AccountDeletionConfirmResponse(user.getDeletionScheduledAt());
        }

        AccountDeletionCode row = codes.findById(user.getId())
                .orElseThrow(() -> new ApiException("DELETION_CODE_EXPIRED",
                        "Ce code a expiré. Demandez-en un nouveau.", HttpStatus.BAD_REQUEST));
        Instant now = Instant.now();
        if (row.consumed() || row.expired(now)) {
            throw new ApiException("DELETION_CODE_EXPIRED",
                    "Ce code a expiré. Demandez-en un nouveau.", HttpStatus.BAD_REQUEST);
        }
        if (row.getAttempts() >= properties.maxAttempts()) {
            throw new ApiException("DELETION_CODE_TOO_MANY_ATTEMPTS",
                    "Trop de codes incorrects. Demandez un nouveau code.", HttpStatus.TOO_MANY_REQUESTS);
        }
        if (!row.matches(hash(request.code()))) {
            int attempts = row.registerFailedAttempt();
            codes.save(row);
            int attemptsLeft = Math.max(0, properties.maxAttempts() - attempts);
            if (attemptsLeft == 0) {
                throw new ApiException("DELETION_CODE_TOO_MANY_ATTEMPTS",
                        "Trop de codes incorrects. Demandez un nouveau code.", HttpStatus.TOO_MANY_REQUESTS);
            }
            throw new InvalidDeletionCodeException(attemptsLeft);
        }

        row.consume();
        codes.save(row);

        return scheduleDeletion(user, String.valueOf(request.reason()), correlationId);
    }

    /**
     * L'EFFET de la suppression, une fois la preuve de possession acquise (AP 4.2).
     *
     * <p><strong>Pourquoi c'est extrait.</strong> La phase 4.2 demande qu'une
     * demande venue du WEB « declenche le meme parcours que l'ecran Supprimer le
     * compte ». Recopier ces quinze lignes dans un second service, c'etait garantir
     * qu'elles divergeraient : un jour l'un revoquerait les sessions et l'autre non.
     * Il y a donc UN seul endroit ou un compte passe en
     * {@code PENDING_DELETION}, et deux facons de prouver qu'on en est le
     * titulaire -- un code lie au compte connecte, ou un code envoye a son adresse.</p>
     *
     * <p>Cette methode ne verifie AUCUNE preuve : c'est a l'appelant de le faire
     * avant. Elle est publique parce que {@code WebAccountDeletionService} en a
     * besoin, et pour aucune autre raison -- aucun controleur ne doit l'appeler
     * directement.</p>
     *
     * <p>Idempotente : un compte deja en attente de suppression rend la meme
     * echeance plutot qu'une erreur.</p>
     */
    @Transactional
    public AccountDeletionConfirmResponse scheduleDeletion(User account, String reason,
            String correlationId) {
        // `reason` n'est qu'une etiquette de journal : l'enumeration du mobile cote
        // ecran, la chaine « web » cote page publique. Rien n'en depend.
        User user = reload(account);
        assertNotPartner(user);
        if (user.getStatus() == UserStatus.PENDING_DELETION && user.getDeletionScheduledAt() != null) {
            return new AccountDeletionConfirmResponse(user.getDeletionScheduledAt());
        }

        Instant now = Instant.now();
        Instant scheduledAt = now.plus(properties.gracePeriod());
        user.setStatus(UserStatus.PENDING_DELETION);
        user.setDeletionRequestedAt(now);
        user.setDeletionScheduledAt(scheduledAt);
        users.save(user);

        // Les sessions partent immédiatement. Les jetons d'accès déjà émis
        // restent valides jusqu'à leur expiration naturelle (30 minutes,
        // jwt.access-token-expiration) : c'est pourquoi le masquage en aval se
        // fait par auteur et non par publication.
        refreshTokens.revokeAll(user);
        reactivationTokens.deleteByUserId(user.getId());

        events.accountDeletionRequested(user, scheduledAt, correlationId);
        log.info("event=ACCOUNT_DELETION_CONFIRMED userId={} reason={} scheduledAt={}",
                user.getId(), reason, scheduledAt);

        return new AccountDeletionConfirmResponse(scheduledAt);
    }

    // ---- 3. Réactiver -----------------------------------------------------

    /**
     * Le jeton remis à la connexion suffit : il prouve que la personne connaît
     * ses identifiants, et la route est publique pour cette raison.
     */
    @Transactional
    public User reactivate(String rawToken, String correlationId) {
        AccountReactivationToken token = reactivationTokens.findByTokenHash(hash(rawToken))
                .filter(candidate -> candidate.usable(Instant.now()))
                .orElseThrow(() -> new ApiException("REACTIVATION_TOKEN_INVALID",
                        "Ce lien de réactivation n'est plus valide. Connectez-vous à nouveau.",
                        HttpStatus.BAD_REQUEST));

        User user = users.findById(token.getUserId())
                .orElseThrow(() -> new ApiException("REACTIVATION_TOKEN_INVALID",
                        "Ce lien de réactivation n'est plus valide. Connectez-vous à nouveau.",
                        HttpStatus.BAD_REQUEST));
        if (user.getStatus() == UserStatus.DELETED) {
            // L'effacement est passé entre la connexion et cet appel : il n'y a
            // plus rien à réactiver.
            throw new ApiException("REACTIVATION_TOKEN_INVALID",
                    "Ce compte a déjà été supprimé définitivement.", HttpStatus.BAD_REQUEST);
        }

        token.consume();
        reactivationTokens.save(token);

        user.setStatus(UserStatus.ACTIVE);
        user.setDeletionRequestedAt(null);
        user.setDeletionScheduledAt(null);
        users.save(user);
        codes.deleteByUserId(user.getId());

        events.accountDeletionCancelled(user, correlationId);
        log.info("event=ACCOUNT_DELETION_CANCELLED userId={}", user.getId());
        return user;
    }

    /**
     * Le jeton remis dans la réponse 403 d'une connexion valide.
     *
     * <p>Appelé par le chemin de connexion, qui a déjà vérifié les
     * identifiants. Lève toujours : c'est sa seule issue.</p>
     */
    @Transactional
    public PendingDeletionException pendingDeletionFailure(User user) {
        String rawToken = UUID.randomUUID().toString() + UUID.randomUUID();
        reactivationTokens.save(AccountReactivationToken.issue(user.getId(), hash(rawToken),
                properties.reactivationTokenTtl()));
        return new PendingDeletionException(user.getDeletionScheduledAt(), rawToken);
    }

    // ---- 4. Effacer -------------------------------------------------------

    /**
     * Efface un compte dû, de façon rejouable.
     *
     * <p>Un compte déjà {@code DELETED} est ignoré : l'ordonnanceur peut
     * repasser, et un redémarrage au milieu d'un lot ne produit pas de second
     * {@code user.deleted} pour le même compte.</p>
     *
     * @return vrai si ce compte a bien été effacé par cet appel
     */
    @Transactional
    public boolean purge(Long userId) {
        User user = users.findById(userId).orElse(null);
        if (user == null || user.getStatus() == UserStatus.DELETED) return false;
        if (user.getStatus() != UserStatus.PENDING_DELETION) return false;
        if (user.getDeletionScheduledAt() == null || user.getDeletionScheduledAt().isAfter(Instant.now())) {
            return false;
        }

        user.setStatus(UserStatus.DELETED);
        // L'adresse est remplacée et non vidée : la colonne porte une contrainte
        // d'unicité, et la personne doit pouvoir se réinscrire avec la même.
        user.setEmail("deleted-" + UUID.randomUUID() + DELETED_EMAIL_DOMAIN);
        user.setPasswordHash(null);
        user.setPhone(null);
        user.setDeletionScheduledAt(null);
        users.save(user);

        oAuthAccounts.deleteByUserId(userId);
        codes.deleteByUserId(userId);
        reactivationTokens.deleteByUserId(userId);
        refreshTokens.revokeAll(user);

        events.accountDeleted(user, null);
        log.info("event=ACCOUNT_DELETED userId={}", userId);
        return true;
    }

    @Transactional(readOnly = true)
    public List<Long> dueAccountIds(int batchSize) {
        return users.findDueForDeletion(Instant.now(), org.springframework.data.domain.PageRequest.of(0, batchSize));
    }

    // ---- outils -----------------------------------------------------------

    /**
     * Le compte refusé.
     *
     * <p>Un compte partenaire porte des engagements envers des tiers —
     * réservations, billets, paiements — que la V1 ne sait pas dénouer. Le refus
     * est explicite plutôt que partiel.</p>
     */
    /**
     * Un partenaire ne supprime pas son compte tout seul (AP 4.2 : la meme regle
     * s'applique au parcours web, et le refus y est SILENCIEUX -- voir
     * {@code WebAccountDeletionService}).
     */
    void assertNotPartner(User user) {
        /*
         * CP 3.0. Le role est desormais RETIRE a un dossier refuse ou suspendu.
         * Le type de compte, lui, ne l'est pas : sans ce second test, un
         * partenaire suspendu pourrait supprimer son compte alors qu'il porte
         * encore des reservations, des billets et des paiements.
         */
        boolean partner = user.getAccountType() == AccountType.PARTNER
                || user.getRoles().stream().anyMatch(role -> role.getCode() == Roles.PARTNER);
        if (partner) {
            throw new ApiException("PARTNER_ACCOUNT_ACTIVE",
                    "Ce compte est rattaché à un espace partenaire.", HttpStatus.CONFLICT);
        }
    }

    /** Relit le compte dans la transaction courante, rôles compris. */
    private User reload(User account) {
        if (account == null) {
            throw new ApiException("USER_NOT_FOUND", "Utilisateur introuvable", HttpStatus.NOT_FOUND);
        }
        return users.findById(account.getId())
                .orElseThrow(() -> new ApiException("USER_NOT_FOUND", "Utilisateur introuvable", HttpStatus.NOT_FOUND));
    }

    static String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 indisponible", exception);
        }
    }

    /** Code faux, avec le nombre d'essais qui restent. */
    public static class InvalidDeletionCodeException extends ApiException {
        private final int attemptsLeft;

        InvalidDeletionCodeException(int attemptsLeft) {
            super("DELETION_CODE_INVALID", "Ce code est incorrect.", HttpStatus.BAD_REQUEST);
            this.attemptsLeft = attemptsLeft;
        }

        public int getAttemptsLeft() {
            return attemptsLeft;
        }
    }
}

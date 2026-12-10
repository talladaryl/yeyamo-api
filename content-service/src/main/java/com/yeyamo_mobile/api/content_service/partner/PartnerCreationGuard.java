package com.yeyamo_mobile.api.content_service.partner;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.content_service.application.ContentException;

/**
 * Un compte partenaire non valide ne cree rien (C5 K1.3).
 *
 * <p><strong>Decision de Daryl.</strong> Un compte partenaire est un compte PRO :
 * tant que son dossier n'est pas {@code APPROVED}, il ne publie ni publication ni
 * story. Un compte EXPLORATEUR n'est pas concerne, et c'est ce que la premiere
 * condition protege.</p>
 *
 * <p><strong>Pourquoi le role du jeton ne suffit pas.</strong> {@code PARTNER}
 * entre dans le jeton a l'approbation et n'en sort JAMAIS : un partenaire suspendu
 * ou repasse en revue le porte encore. Le role dit donc « ce compte agit en tant
 * que partenaire », pas « ce partenaire a le droit de publier ». Le droit vient du
 * STATUT, et le statut vient de partner-service.</p>
 *
 * <p><strong>Pourquoi une projection et non un appel.</strong> Interroger
 * partner-service a chaque {@code POST} ferait dependre toute publication de la
 * disponibilite d'un autre service, et ajouterait un aller-retour reseau par
 * requete. La projection est alimentee par Kafka ({@code partner.status_changed})
 * et lue en local. C'est le choix deja fait par event-service, ticket-service,
 * booking-service, catalog-service et commerce-service : un seul modele, cinq
 * fois eprouve.</p>
 *
 * <p><strong>Ferme par defaut, avec UNE exception bornee.</strong> Un porteur du
 * role absent de la projection est REFUSE : l'ignorance ne vaut pas autorisation.
 * Mais si la projection est entierement VIDE, tout le monde est autorise, et un
 * avertissement est journalise.</p>
 *
 * <p>Pourquoi cette exception. Une projection vide ne veut pas dire « aucun
 * partenaire n'est approuve », elle veut dire « le consommateur n'a pas encore
 * rattrape son retard ». Le groupe de consommateurs est neuf et lit le topic
 * depuis le debut ({@code auto-offset-reset=earliest}), donc il se remplit seul --
 * tant que les evenements sont encore dans la retention de Kafka, ce que personne
 * ne peut garantir. Fermer dans ce cas-la empecherait TOUS les partenaires, y
 * compris approuves, de publier : une panne bien plus grave que la regle qu'on
 * cherche a appliquer. L'exception ne peut pas etre declenchee par un partenaire
 * manquant, seulement par une projection qui n'a jamais rien recu.</p>
 */
@Component
public class PartnerCreationGuard {
    private static final Logger log = LoggerFactory.getLogger(PartnerCreationGuard.class);
    private static final String PARTNER_ROLE = "ROLE_PARTNER";

    private final PartnerStatusProjectionRepository partners;

    public PartnerCreationGuard(PartnerStatusProjectionRepository partners) {
        this.partners = partners;
    }

    /**
     * Refuse 403 {@code PARTNER_NOT_APPROVED} si l'appelant agit en partenaire sans
     * en avoir le droit. Ne fait rien pour un explorateur ni pour un administrateur.
     */
    @Transactional(readOnly = true)
    public void requireCreationAllowed(Authentication authentication) {
        if (authentication == null || isPrivileged(authentication) || !isPartner(authentication)) {
            return;
        }
        String owner = authentication.getName();
        String status = partners.findByOwnerUserId(owner)
                .map(PartnerStatusProjection::getStatus)
                .orElse(null);
        if (PartnerStatusProjection.APPROVED.equals(status)) {
            return;
        }
        if (status == null && partners.count() == 0L) {
            // La projection n'a jamais rien recu : le consommateur n'a pas rattrape
            // son retard. Refuser ici bloquerait tous les partenaires.
            log.warn("event=CONTENT_PARTNER_PROJECTION_EMPTY action=allowed "
                    + "hint=verifiez la consommation de partner-events");
            return;
        }
        // Le statut, jamais l'identifiant du compte : un journal n'a pas a porter
        // qui a ete refuse, seulement pourquoi.
        log.info("event=CONTENT_PARTNER_CREATION_REFUSED status={}", status == null ? "UNKNOWN" : status);
        throw new ContentException("PARTNER_NOT_APPROVED",
                "Votre dossier partenaire doit etre valide avant de pouvoir publier");
    }

    private boolean isPartner(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(PARTNER_ROLE::equals);
    }

    /** Un administrateur ou un moderateur n'est pas soumis a cette barriere. */
    private boolean isPrivileged(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(authority -> authority.equals("ROLE_ADMIN")
                        || authority.equals("ROLE_SUPER_ADMIN")
                        || authority.equals("ROLE_MODERATOR"));
    }
}

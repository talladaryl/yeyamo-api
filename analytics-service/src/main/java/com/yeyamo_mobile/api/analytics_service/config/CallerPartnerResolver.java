package com.yeyamo_mobile.api.analytics_service.config;

import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.analytics_service.models.PartnerDimension;
import com.yeyamo_mobile.api.analytics_service.repository.PartnerDimensionRepository;

/**
 * Le dossier partenaire du compte APPELANT (G4 R76, point 4).
 *
 * <p>Le partenaire vient du jeton, jamais d'un parametre du client :
 * {@code /partners/me/dashboard} ne prend aucun identifiant, et le seul chemin
 * vers un identifiant de partenaire passe par {@code authentication.getName()},
 * c'est-a-dire le sujet du jeton signe. Un appelant ne peut donc pas demander
 * les chiffres d'un autre dossier -- il n'existe aucun parametre pour le
 * nommer.</p>
 *
 * <p>C'est plus fort qu'une garde de lecture : la route
 * {@code /partners/{partnerId}/dashboard} doit, elle, VERIFIER que l'appelant a
 * le droit. Ici il n'y a rien a verifier, parce qu'il n'y a rien a falsifier.</p>
 */
@Component("callerPartner")
public class CallerPartnerResolver {
    private static final Logger log = LoggerFactory.getLogger(CallerPartnerResolver.class);

    private final PartnerDimensionRepository partners;

    public CallerPartnerResolver(PartnerDimensionRepository partners) {
        this.partners = partners;
    }

    /**
     * Le dossier du compte authentifie, ou vide s'il n'en a pas.
     *
     * <p>Vide n'est pas une panne : un explorateur, ou un compte sans profil,
     * n'a simplement pas de dossier partenaire.</p>
     */
    public Optional<UUID> partnerId(Authentication authentication) {
        if (authentication == null || authentication.getName() == null
                || authentication.getName().isBlank()) {
            log.warn("event=PARTNER_DASHBOARD_DENIED reason=NO_SUBJECT");
            return Optional.empty();
        }
        Optional<UUID> resolved = partners.findByOwnerUserId(authentication.getName())
                .map(PartnerDimension::getPartnerId);
        if (resolved.isEmpty()) {
            // Jamais l'identifiant du compte : le motif suffit a diagnostiquer.
            log.info("event=PARTNER_DASHBOARD_NO_PARTNER_FILE");
        }
        return resolved;
    }
}

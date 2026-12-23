package com.yeyamo_mobile.api.analytics_service.config;

import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.*;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

import com.yeyamo_mobile.api.analytics_service.repository.PartnerDimensionRepository;

@Component("analyticsAccess")
public class AnalyticsAccess {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AnalyticsAccess.class);

    private final PartnerDimensionRepository partners;
    private final RestClient partnerService;

    public AnalyticsAccess(PartnerDimensionRepository partners) {
        this.partners = partners;
        this.partnerService = null;
    }

    @Autowired
    public AnalyticsAccess(PartnerDimensionRepository partners,
            @Value("${yeyamo.services.partner-url:http://partner-service:8087}")
            String partnerUrl) {
        this.partners = partners;
        this.partnerService = RestClient.create(partnerUrl);
    }

    /**
     * Si ce compte peut lire les chiffres de ce partenaire.
     *
     * <p>La question est posee a partner-service, qui seul detient le
     * proprietaire du dossier et les permissions de son equipe.
     * {@code PartnerStaffService.allowed} accorde TOUTE permission au
     * proprietaire avant meme de regarder {@code partner_memberships} : un
     * partenaire sans equipe est donc autorise, et c'est verifie en production
     * (aucune ligne de membre pour le dossier {@code d37633a9-…}).</p>
     *
     * <p><strong>T2-A 6.</strong> Ce refus n'etait pas la cause du 403 mesure --
     * la Gateway refusait avant -- mais il etait INDIAGNOSTIQUABLE : toute
     * exception devenait {@code false}, sans une ligne de journal. Un refus
     * reste un refus, et il laisse desormais une trace.</p>
     */
    public boolean canReadPartner(Authentication authentication, UUID partnerId) {
        if (isAdmin(authentication)) {
            return true;
        }
        if (partnerService != null) {
            if (!(authentication instanceof JwtAuthenticationToken jwt)) {
                log.warn("event=PARTNER_ANALYTICS_DENIED reason=NO_BEARER_TOKEN");
                return false;
            }
            try {
                PermissionResponse response = partnerService.get()
                    .uri("/api/v1/partners/{partnerId}/staff/permissions/{permission}",
                        partnerId, "partner:analytics-view")
                    .header(HttpHeaders.AUTHORIZATION,
                        "Bearer " + jwt.getToken().getTokenValue())
                    .retrieve().body(PermissionResponse.class);
                boolean allowed = response != null && response.allowed();
                if (!allowed) {
                    // Jamais l'identifiant du compte : la decision suffit a diagnostiquer.
                    log.warn("event=PARTNER_ANALYTICS_DENIED reason=PERMISSION_REFUSED partnerId={}", partnerId);
                }
                return allowed;
            } catch (RuntimeException unavailable) {
                /*
                 * Refus FERME, et c'est volontaire : on n'ouvre pas des chiffres
                 * d'affaires parce que partner-service est momentanement muet. Mais
                 * le refus est trace, sinon il est impossible de distinguer
                 * « ce compte n'y a pas droit » de « le voisin est en panne ».
                 */
                log.warn("event=PARTNER_ANALYTICS_DENIED reason=PARTNER_SERVICE_UNAVAILABLE partnerId={} errorType={}",
                        partnerId, unavailable.getClass().getSimpleName());
                return false;
            }
        }
        /*
         * Repli reserve aux tests isoles : en production le constructeur annote
         * @Autowired est toujours choisi, donc {@code partnerService} n'est jamais
         * nul et cette branche n'est pas atteinte.
         */
        return partners.findById(partnerId)
                .map(partner -> authentication.getName().equals(partner.getOwnerUserId()))
                .orElse(false);
    }

    private record PermissionResponse(boolean allowed) {}

    public boolean canReadUser(Authentication authentication, String userId) {
        return isAdmin(authentication) || authentication.getName().equals(userId);
    }

    private boolean isAdmin(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN")
                        || authority.getAuthority().equals("ROLE_SUPER_ADMIN"));
    }

    private String first(JwtAuthenticationToken jwt, String... claims) {
        for (String claim : claims) {
            Object value = jwt.getToken().getClaim(claim);
            if (value != null && !value.toString().isBlank()) {
                return value.toString();
            }
        }
        return null;
    }
}

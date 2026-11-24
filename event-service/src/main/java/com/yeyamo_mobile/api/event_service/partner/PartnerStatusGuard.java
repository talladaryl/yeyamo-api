package com.yeyamo_mobile.api.event_service.partner;

import java.util.Map;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.event_service.exception.ApiException;

/**
 * Le statut du partenaire, et lui seul, autorise une ecriture.
 *
 * <p>Dans ce service, la creation d'une sortie est partagee : un explorateur cree la
 * sienne par la meme route qu'un partenaire. Le role {@code PARTNER} sert donc a
 * reconnaitre qui agit <em>en tant que</em> partenaire, et le statut decide s'il en a
 * le droit. Un porteur du role absent de la projection est refuse — ferme par
 * defaut — tandis qu'un explorateur sans role partenaire n'est pas concerne.</p>
 */
@Component
public class PartnerStatusGuard {
    private final PartnerStatusProjectionRepository partners;

    public PartnerStatusGuard(PartnerStatusProjectionRepository partners) {
        this.partners = partners;
    }

    /** Leve 403 {@code PARTNER_NOT_APPROVED} si l'appelant agit en partenaire sans y avoir droit. */
    @Transactional(readOnly = true)
    public void requireWritable(Authentication authentication) {
        if (authentication == null || isPrivileged(authentication) || !isPartner(authentication)) {
            return;
        }
        Optional<PartnerStatusProjection> projection = partners.findByOwnerUserId(authentication.getName());
        if (projection.isEmpty()) {
            throw refusal("UNKNOWN");
        }
        if (!projection.get().isApproved()) {
            throw refusal(projection.get().getStatus());
        }
    }

    /**
     * L'identifiant du partenaire approuve rattache a ce compte.
     *
     * <p>C'est le serveur qui renseigne {@code partner_id} : un identifiant envoye
     * par le client est ignore, pour qu'un partenaire ne puisse pas publier au nom
     * d'un autre.</p>
     */
    @Transactional(readOnly = true)
    public java.util.UUID approvedPartnerId(String ownerUserId) {
        PartnerStatusProjection projection = partners.findByOwnerUserId(ownerUserId).orElse(null);
        if (projection == null) {
            throw refusal("UNKNOWN");
        }
        if (!projection.isApproved()) {
            throw refusal(projection.getStatus());
        }
        return projection.getPartnerId();
    }

    /** Vrai si ce partenaire est approuve. Faux s'il est inconnu. */
    @Transactional(readOnly = true)
    public boolean isApproved(String ownerUserId) {
        return partners.findByOwnerUserId(ownerUserId).filter(PartnerStatusProjection::isApproved).isPresent();
    }

    private ApiException refusal(String status) {
        return new ApiException("PARTNER_NOT_APPROVED",
                "Votre compte partenaire doit etre valide pour effectuer cette action",
                HttpStatus.FORBIDDEN, Map.of("status", status));
    }

    private boolean isPartner(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_PARTNER".equals(authority.getAuthority()));
    }

    private boolean isPrivileged(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority())
                        || "ROLE_SUPER_ADMIN".equals(authority.getAuthority()));
    }
}

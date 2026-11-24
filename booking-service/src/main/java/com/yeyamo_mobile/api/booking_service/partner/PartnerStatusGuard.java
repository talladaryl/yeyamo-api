package com.yeyamo_mobile.api.booking_service.partner;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Le statut du partenaire, et lui seul, autorise une ecriture ou une vente. Un
 * partenaire absent de la projection est refuse : ferme par defaut.
 */
@Component
public class PartnerStatusGuard {
    private final PartnerStatusProjectionRepository partners;

    public PartnerStatusGuard(PartnerStatusProjectionRepository partners) {
        this.partners = partners;
    }

    /** Ecriture d'un partenaire identifie par son compte. */
    @Transactional(readOnly = true)
    public void requireWritable(String ownerUserId) {
        PartnerStatusProjection projection = partners.findByOwnerUserId(ownerUserId).orElse(null);
        if (projection == null) {
            throw notApproved("UNKNOWN");
        }
        if (!projection.isApproved()) {
            throw notApproved(projection.getStatus());
        }
    }

    /** Ecriture au nom d'un partenaire designe par son identifiant. */
    @Transactional(readOnly = true)
    public void requireWritablePartner(UUID partnerId) {
        PartnerStatusProjection projection = partnerId == null ? null : partners.findById(partnerId).orElse(null);
        if (projection == null) {
            throw notApproved("UNKNOWN");
        }
        if (!projection.isApproved()) {
            throw notApproved(projection.getStatus());
        }
    }

    /** Vente au nom d'un partenaire : refus en 409, le panier n'est pas une faute de l'acheteur. */
    @Transactional(readOnly = true)
    public void requireSellable(UUID partnerId) {
        PartnerStatusProjection projection = partnerId == null ? null : partners.findById(partnerId).orElse(null);
        if (projection == null || !projection.isApproved()) {
            throw new PartnerStatusException("PARTNER_UNAVAILABLE",
                    "Ce partenaire n'accepte plus de reservations pour le moment", HttpStatus.CONFLICT,
                    Map.of("status", projection == null ? "UNKNOWN" : projection.getStatus()));
        }
    }

    /** Vente au nom du partenaire rattache a ce compte : refus en 409. */
    @Transactional(readOnly = true)
    public void requireSellableOwner(String ownerUserId) {
        PartnerStatusProjection projection = ownerUserId == null ? null
                : partners.findByOwnerUserId(ownerUserId).orElse(null);
        if (projection == null) {
            // Un creneau sans partenaire connu n'est pas une offre de partenaire : rien a bloquer.
            return;
        }
        if (!projection.isApproved()) {
            throw new PartnerStatusException("PARTNER_UNAVAILABLE",
                    "Ce partenaire n'accepte plus de reservations pour le moment", HttpStatus.CONFLICT,
                    Map.of("status", projection.getStatus()));
        }
    }

    /** Vrai si ce partenaire est approuve. Faux s'il est inconnu. */
    @Transactional(readOnly = true)
    public boolean isApproved(UUID partnerId) {
        return partnerId != null && partners.findById(partnerId).filter(PartnerStatusProjection::isApproved).isPresent();
    }

    /** Le partenaire rattache a ce compte, quel que soit son statut. */
    @Transactional(readOnly = true)
    public Optional<PartnerStatusProjection> byOwner(String ownerUserId) {
        return partners.findByOwnerUserId(ownerUserId);
    }

    private PartnerStatusException notApproved(String status) {
        return new PartnerStatusException("PARTNER_NOT_APPROVED",
                "Votre compte partenaire doit etre valide pour effectuer cette action",
                HttpStatus.FORBIDDEN, Map.of("status", status));
    }
}

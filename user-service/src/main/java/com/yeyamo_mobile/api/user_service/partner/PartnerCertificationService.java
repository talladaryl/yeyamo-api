package com.yeyamo_mobile.api.user_service.partner;

import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Qui porte le badge « partenaire certifie » (C5 K2).
 *
 * <p><strong>Une seule regle, et elle est stricte :</strong> le dossier partenaire
 * est {@code APPROVED}. Tout autre statut -- en revue, incomplet, refuse,
 * SUSPENDU -- ne certifie pas. Un partenaire suspendu perd donc son badge
 * immediatement, sans code particulier : il suffit que la regle ne connaisse que
 * {@code APPROVED}.</p>
 *
 * <p>Le role {@code PARTNER} du jeton ne peut pas servir ici : il n'est jamais
 * retire, donc il survit a une suspension. Et de toute facon le badge est affiche
 * a des TIERS, qui n'ont pas le jeton de la personne regardee.</p>
 */
@Service
public class PartnerCertificationService {
    private final PartnerStatusProjectionRepository partners;

    public PartnerCertificationService(PartnerStatusProjectionRepository partners) {
        this.partners = partners;
    }

    /** Vrai si ce compte est un partenaire approuve. */
    @Transactional(readOnly = true)
    public boolean isCertified(String ownerUserId) {
        if (ownerUserId == null || ownerUserId.isBlank()) {
            return false;
        }
        return partners.findByOwnerUserId(ownerUserId)
                .filter(PartnerStatusProjection::isApproved)
                .isPresent();
    }

    /**
     * Ceux de ces comptes qui sont des partenaires approuves, en UNE requete.
     *
     * <p>Rend un ensemble vide pour une demande vide, sans toucher a la base.</p>
     */
    @Transactional(readOnly = true)
    public Set<String> certifiedAmong(Collection<String> ownerUserIds) {
        if (ownerUserIds == null || ownerUserIds.isEmpty()) {
            return Set.of();
        }
        Set<String> wanted = ownerUserIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .collect(Collectors.toSet());
        if (wanted.isEmpty()) {
            return Set.of();
        }
        return partners.findByOwnerUserIdIn(wanted).stream()
                .filter(PartnerStatusProjection::isApproved)
                .map(PartnerStatusProjection::getOwnerUserId)
                .collect(Collectors.toSet());
    }
}

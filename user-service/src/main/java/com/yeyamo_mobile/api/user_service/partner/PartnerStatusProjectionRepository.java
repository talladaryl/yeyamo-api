package com.yeyamo_mobile.api.user_service.partner;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PartnerStatusProjectionRepository extends JpaRepository<PartnerStatusProjection, UUID> {
    Optional<PartnerStatusProjection> findByOwnerUserId(String ownerUserId);

    /**
     * Les projections de plusieurs comptes, en UNE requete (C5 K2.1).
     *
     * <p>L'identite des auteurs est resolue par lot -- le fil en demande jusqu'a
     * cinquante d'un coup. Une requete par auteur multiplierait les allers-retours
     * a la base par le nombre de publications affichees.</p>
     */
    List<PartnerStatusProjection> findByOwnerUserIdIn(Collection<String> ownerUserIds);
}

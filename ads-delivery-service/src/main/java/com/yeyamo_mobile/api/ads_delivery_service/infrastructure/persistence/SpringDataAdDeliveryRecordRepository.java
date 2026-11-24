package com.yeyamo_mobile.api.ads_delivery_service.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SpringDataAdDeliveryRecordRepository extends JpaRepository<AdDeliveryRecordEntity, String> {
    boolean existsByDeliveryId(String deliveryId);

    /**
     * Anonymise les diffusions vues par cette personne.
     *
     * <p>La ligne et le comptage restent -- ils servent aux statistiques et a
     * la facturation des annonceurs -- mais l'identifiant part. La colonne
     * {@code user_id} est deja nullable (V1), aucune contrainte a lever.</p>
     */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update AdDeliveryRecordEntity e set e.userId = null where e.userId = :userId")
    int anonymiseByUserId(@org.springframework.data.repository.query.Param("userId") String userId);
}

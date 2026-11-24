package com.yeyamo_mobile.api.recommendation_service.infrastructure.persistence;import org.springframework.data.jpa.repository.JpaRepository;public interface PreferenceRepository extends JpaRepository<PreferenceEntity,String>{
    /**
     * Les preferences de recommandation de cette personne.
     *
     * <p>Volontairement <strong>pas</strong> un {@code delete} JPQL en masse :
     * PreferenceEntity porte trois {@code @ElementCollection}
     * ({@code recommendation_preference_countries}, {@code ..._languages},
     * {@code ..._interests}), et un delete en masse ne les cascade pas -- il
     * laisserait des lignes orphelines rattachees a un user_id efface. Le
     * chargement puis {@code delete(entity)} fait retirer les collections par
     * Hibernate.</p>
     */
    java.util.Optional<PreferenceEntity> findByUserId(String userId);
}

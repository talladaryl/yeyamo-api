package com.yeyamo_mobile.api.place_service.proposal;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Les propositions de lieu, par sujet.
 *
 * <p>La clé est le couple {@code (subject_type, subject_id)} depuis P5 : un
 * {@code existsById} prend donc une {@link PlaceEventProposal.Key}, et non plus un
 * identifiant d'événement nu.</p>
 */
public interface PlaceEventProposalRepository extends JpaRepository<PlaceEventProposal, PlaceEventProposal.Key> {

    /** Tous les sujets rattachés à un lieu : événements et offres. */
    List<PlaceEventProposal> findByPlaceId(UUID placeId);
}

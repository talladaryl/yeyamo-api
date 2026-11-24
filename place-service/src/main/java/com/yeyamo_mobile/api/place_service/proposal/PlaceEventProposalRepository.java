package com.yeyamo_mobile.api.place_service.proposal;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PlaceEventProposalRepository extends JpaRepository<PlaceEventProposal, String> {
    List<PlaceEventProposal> findByPlaceId(UUID placeId);
}

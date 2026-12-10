package com.yeyamo_mobile.api.event_service.dto;

import java.time.Instant;
import java.util.UUID;

import com.yeyamo_mobile.api.event_service.enums.EventStatus;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;

public class EventUpdateRequest {

    @NotBlank
    @Size(max = 255)
    private String title;

    private String description;

    private UUID coverMediaId;

    /** De 1 a 5 identifiants de medias. Absente, la galerie n'est pas touchee. */
    @Size(max = 5)
    private java.util.List<UUID> mediaIds;

    /** Rattacher l'evenement a un lieu publie. Exclusif avec {@code proposedPlace}. */
    private UUID placeId;

    /** Signaler un nouveau lieu. Exclusif avec {@code placeId}. */
    @Valid
    private ProposedPlaceRequest proposedPlace;

    @Size(max = 255) private String locationName;
    @Size(max = 500) private String locationAddress;
    private Double locationLatitude;
    private Double locationLongitude;
    /** Reference du lieu choisi dans la recherche d'adresse. Facultative. */
    @Size(max = 512) private String locationPlaceId;

    @NotNull
    @Future
    private Instant startAt;

    @NotNull
    private Instant endAt;

    /** Facultative pour un evenement de partenaire. */
    @Min(1)
    private Integer capacity;

    @Valid
    private SocialDistributionRequest socialDistribution;

    public UUID getPlaceId() { return placeId; }

    public void setPlaceId(UUID placeId) { this.placeId = placeId; }

    public ProposedPlaceRequest getProposedPlace() { return proposedPlace; }

    public void setProposedPlace(ProposedPlaceRequest proposedPlace) { this.proposedPlace = proposedPlace; }

    public String getLocationName() { return locationName; }

    public void setLocationName(String locationName) { this.locationName = locationName; }

    public String getLocationAddress() { return locationAddress; }

    public void setLocationAddress(String locationAddress) { this.locationAddress = locationAddress; }

    public Double getLocationLatitude() { return locationLatitude; }

    public void setLocationLatitude(Double locationLatitude) { this.locationLatitude = locationLatitude; }

    public String getLocationPlaceId() { return locationPlaceId; }

    public void setLocationPlaceId(String locationPlaceId) { this.locationPlaceId = locationPlaceId; }

    public Double getLocationLongitude() { return locationLongitude; }

    public void setLocationLongitude(Double locationLongitude) { this.locationLongitude = locationLongitude; }

    public java.util.List<UUID> getMediaIds() { return mediaIds; }

    public void setMediaIds(java.util.List<UUID> mediaIds) { this.mediaIds = mediaIds; }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public UUID getCoverMediaId() {
        return coverMediaId;
    }

    public void setCoverMediaId(UUID coverMediaId) {
        this.coverMediaId = coverMediaId;
    }

    public Instant getStartAt() {
        return startAt;
    }

    public void setStartAt(Instant startAt) {
        this.startAt = startAt;
    }

    public Instant getEndAt() {
        return endAt;
    }

    public void setEndAt(Instant endAt) {
        this.endAt = endAt;
    }

    public Integer getCapacity() {
        return capacity;
    }

    public void setCapacity(Integer capacity) {
        this.capacity = capacity;
    }

    public SocialDistributionRequest getSocialDistribution() { return socialDistribution; }
    public void setSocialDistribution(SocialDistributionRequest socialDistribution) { this.socialDistribution = socialDistribution; }
}

package com.yeyamo_mobile.api.event_service.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Un lieu que le partenaire signale lui-meme, parce qu'il n'est pas encore dans
 * YeYamo. Il sera verifie avant d'entrer au catalogue des lieux ; l'evenement, lui,
 * est visible des sa publication.
 */
public record ProposedPlaceRequest(
        @NotBlank @Size(max = 255) String name,
        @NotBlank @Size(max = 500) String address,
        @Size(max = 160) String city,
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude,
        String categoryId) {
}

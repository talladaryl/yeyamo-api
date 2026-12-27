package com.yeyamo_mobile.api.place_service.dto;

import java.util.UUID;

/**
 * Le resume interne d'un lieu, lu sans charger l'entite {@code Place}.
 *
 * <p><strong>Pourquoi ce type existe (suite de l'incident catalog du 27/12).</strong>
 * {@code InternalPlaceSummaryController} chargeait un {@code Place} puis lisait
 * {@code place.getCity().getName()}. {@code Place.city} est
 * {@code @ManyToOne(fetch = FetchType.LAZY)} ({@code Place:66}), le controleur
 * n'est pas transactionnel et place-service tourne avec
 * {@code spring.jpa.open-in-view=false}
 * ({@code cloud-conf-yeyamo/place-service.properties:14}) : la lecture se faisait
 * donc sur un mandataire sans session. C'est exactement le defaut qui a coupe la
 * reponse de catalog-service, a une association pres.</p>
 *
 * <p>Les noms des composants reprennent ceux de l'ancien
 * {@code InternalPlaceSummaryController.PlaceSummary} : le contrat JSON rendu a
 * event-service et a booking-service est inchange.</p>
 */
public record InternalPlaceSummary(UUID id, String name, String address, String city, String countryCode,
        Double latitude, Double longitude, String status) {}

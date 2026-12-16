package com.yeyamo_mobile.api.event_service.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.event_service.enums.EventStatus;
import com.yeyamo_mobile.api.event_service.enums.EventVisibility;
import com.yeyamo_mobile.api.event_service.models.Event;

import tools.jackson.databind.json.JsonMapper;

/**
 * Les coordonnees d'une sortie sortent bien de l'API (C6 R3).
 *
 * <p>Meme raison que pour les lieux : l'ecran de trajet de C6 R2 lit
 * {@code locationLatitude} et {@code locationLongitude}, et l'application masque
 * son bouton quand la position est inconnue. Un renommage ferait donc
 * disparaitre « Voir le trajet » sans aucune erreur visible.</p>
 *
 * <p>Deux cas, et ils comptent autant l'un que l'autre : une sortie dont le
 * point de rencontre a ete signale par l'organisateur porte ses propres
 * coordonnees, tandis qu'une sortie rattachee a un lieu Yeyamo ne les porte pas
 * -- elles appartiennent alors au lieu, et c'est {@code placeId} qui permet de
 * les aller chercher. L'application applique exactement cette regle.</p>
 */
class OutingCoordinatesContractTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    @DisplayName("Un point de rencontre signale porte ses coordonnees")
    void aReportedMeetingPointCarriesItsCoordinates() {
        Event event = outing();
        event.setLocationLatitude(3.8480);
        event.setLocationLongitude(11.5021);

        var json = mapper.readTree(mapper.writeValueAsString(EventResponse.from(event)));

        assertEquals(3.8480, json.path("locationLatitude").asDouble());
        assertEquals(11.5021, json.path("locationLongitude").asDouble());
    }

    @Test
    @DisplayName("Une sortie rattachee a un lieu rend null, et designe le lieu")
    void anOutingOnAPlacePointsToThePlace() {
        Event event = outing();
        UUID place = UUID.randomUUID();
        event.setPlaceId(place);

        var json = mapper.readTree(mapper.writeValueAsString(EventResponse.from(event)));

        assertTrue(json.path("locationLatitude").isNull(), "la position appartient alors au lieu");
        assertEquals(place.toString(), json.path("placeId").asString(),
            "sans placeId, l'application n'aurait aucun moyen d'aller chercher la position");
    }

    private Event outing() {
        Event event = new Event();
        event.setId(UUID.randomUUID());
        event.setOwnerUserId("organizer-1");
        event.setLocationName("Marché central");
        event.setVisibility(EventVisibility.PUBLIC);
        event.setTitle("Sortie découverte");
        event.setStartAt(Instant.parse("2026-12-20T18:00:00Z"));
        event.setEndAt(Instant.parse("2026-12-20T22:00:00Z"));
        event.setStatus(EventStatus.PUBLISHED);
        return event;
    }
}

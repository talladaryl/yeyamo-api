package com.yeyamo_mobile.api.place_service.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.place_service.enums.PlaceStatus;
import com.yeyamo_mobile.api.place_service.models.Place;
import com.yeyamo_mobile.api.place_service.repository.PlaceRepository;

/**
 * P1 b - Le catalogue redevient le miroir du statut REEL de chaque lieu.
 *
 * <p><strong>Ce qu'on a constate.</strong> Deux documents PLACE restent inactifs
 * dans {@code yeyamo_discovery} parce que leur actif de catalogue est
 * {@code DRAFT} : {@code DiscoveryEventConsumer:36} lit le statut de l'ACTIF. Le
 * seul mecanisme qui remettait les deux en phase,
 * {@link PublishedPlaceResyncBackfill}, porte sa marque depuis H2 et ne
 * republiera plus : un statut change apres ce deploiement reste desaccorde pour
 * toujours.</p>
 *
 * <p>Ce test eprouve les trois promesses : il republie TOUT, il n'ecrit rien dans
 * place-service, et il ne se joue qu'une fois.</p>
 */
class PlaceCatalogStatusResyncBackfillTests {

    private final PlaceRepository places = mock(PlaceRepository.class);
    private final PlacePublicationBackfillRepository marks = mock(PlacePublicationBackfillRepository.class);
    private final PlaceEventPublisher events = mock(PlaceEventPublisher.class);
    private final PlaceCatalogStatusResyncBackfill backfill =
            new PlaceCatalogStatusResyncBackfill(places, marks, events);

    /**
     * Tous les statuts, et non les seuls publies.
     *
     * <p>C'est la difference avec le v1 : celui-la ne republiait que
     * {@code PUBLISHED}, il ne pouvait donc pas corriger un actif reste publie
     * alors que le lieu est archive.</p>
     */
    @Test
    @DisplayName("chaque lieu est republie, quel que soit son statut")
    void everyPlaceIsRepublishedWhateverItsStatus() {
        Place published = place(PlaceStatus.PUBLISHED);
        Place draft = place(PlaceStatus.DRAFT);
        Place archived = place(PlaceStatus.ARCHIVED);
        when(places.findAll()).thenReturn(List.of(published, draft, archived));

        assertEquals(3, backfill.resyncOnce());

        verify(events).publishUpdated(published);
        verify(events).publishUpdated(draft);
        verify(events).publishUpdated(archived);
    }

    /** Aucune ecriture sur un lieu : il redit ce qui est deja vrai. */
    @Test
    @DisplayName("aucun lieu n'est modifie")
    void noPlaceIsModified() {
        when(places.findAll()).thenReturn(List.of(place(PlaceStatus.PUBLISHED)));

        backfill.resyncOnce();

        verify(places, never()).save(any());
        verify(places, never()).saveAll(any());
    }

    @Test
    @DisplayName("une fois marque, il ne republie plus rien")
    void onceMarkedItRepublishesNothing() {
        when(marks.existsById(PlaceCatalogStatusResyncBackfill.RUN_ID)).thenReturn(true);

        assertEquals(0, backfill.resyncOnce());

        verify(places, never()).findAll();
        verify(events, never()).publishUpdated(any());
    }

    /** La marque est posee meme quand il n'y a rien a republier. */
    @Test
    @DisplayName("sans aucun lieu, il se marque quand meme")
    void withoutAnyPlaceItStillMarksItself() {
        when(places.findAll()).thenReturn(List.of());

        assertEquals(0, backfill.resyncOnce());

        verify(marks, times(1)).save(any());
    }

    /** Sa marque est distincte de celle des deux autres rattrapages. */
    @Test
    @DisplayName("sa marque ne recouvre aucune autre")
    void itsMarkOverlapsNoOther() {
        assertEquals("place.catalog_status_resync.v1", PlaceCatalogStatusResyncBackfill.RUN_ID);
        assertEquals(false, PlaceCatalogStatusResyncBackfill.RUN_ID.equals(PublishedPlaceResyncBackfill.RUN_ID));
    }

    private static Place place(PlaceStatus status) {
        Place place = new Place();
        place.setId(UUID.randomUUID());
        place.setName("Lieu " + status);
        place.setStatus(status);
        return place;
    }
}

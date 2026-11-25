package com.yeyamo_mobile.api.booking_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.yeyamo_mobile.api.booking_service.application.OfferDtos.CreateOffer;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.ProposedPlace;
import com.yeyamo_mobile.api.booking_service.application.OfferDtos.UpdateOffer;
import com.yeyamo_mobile.api.booking_service.application.port.BookingOutboxPort;
import com.yeyamo_mobile.api.booking_service.domain.BookingException;
import com.yeyamo_mobile.api.booking_service.domain.CancellationWindow;
import com.yeyamo_mobile.api.booking_service.domain.OfferKind;
import com.yeyamo_mobile.api.booking_service.domain.OfferStatus;
import com.yeyamo_mobile.api.booking_service.domain.ProposedPlaceStatus;
import com.yeyamo_mobile.api.booking_service.infrastructure.client.OfferMediaClient;
import com.yeyamo_mobile.api.booking_service.infrastructure.client.PlaceSummaryClient;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.ActivitySlotRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferMediaRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingRepository;
import com.yeyamo_mobile.api.booking_service.partner.PartnerStatusException;
import com.yeyamo_mobile.api.booking_service.partner.PartnerStatusGuard;
import com.yeyamo_mobile.api.booking_service.partner.PartnerStatusProjection;

/**
 * Une offre réservable : ses deux types, ses valeurs par défaut, son lieu, ses images,
 * sa publication, et ce qui se ferme dès la première réservation.
 */
class OfferServiceTests {

    private static final UUID PARTNER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID PLACE = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final String OWNER = "owner-1";

    private final BookableOfferRepository offers = mock(BookableOfferRepository.class);
    private final BookableOfferMediaRepository media = mock(BookableOfferMediaRepository.class);
    private final ActivitySlotRepository slots = mock(ActivitySlotRepository.class);
    private final BookingRepository bookings = mock(BookingRepository.class);
    private final PartnerStatusGuard partnerStatus = mock(PartnerStatusGuard.class);
    private final BookingOutboxPort outbox = mock(BookingOutboxPort.class);
    private final OfferMediaClient mediaClient = mock(OfferMediaClient.class);
    private final PlaceSummaryClient places = mock(PlaceSummaryClient.class);

    private OfferService service;

    @BeforeEach
    void setUp() {
        service = new OfferService(offers, media, slots, bookings, partnerStatus, outbox, mediaClient, places);
        when(offers.save(any(BookableOfferEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(media.findByOfferIdOrderByPositionAsc(any())).thenReturn(List.of());
        when(partnerStatus.byOwner(OWNER)).thenReturn(Optional.of(projection()));
        when(places.requirePublished(PLACE)).thenReturn(publishedPlace());
    }

    // ------------------------------------------------------------- création

    @Test
    @DisplayName("Une activité naît en brouillon, avec 48 heures d'annulation et sans acompte")
    void activityDefaults() {
        var detail = service.create(activity(new BigDecimal("2500")), OWNER, "c1");

        assertEquals(OfferStatus.DRAFT, detail.status());
        assertEquals(OfferKind.ACTIVITY, detail.kind());
        assertEquals(CancellationWindow.HOURS_48, detail.cancellationWindow());
        // Ni acompte ni tolerance de retard : ces deux notions n'existent que pour une table.
        assertNull(detail.depositRate());
        assertNull(detail.lateToleranceMinutes());
        assertEquals(10, detail.maxPartySize());
    }

    @Test
    @DisplayName("Une table naît avec 2 heures d'annulation, 20 % d'acompte et 30 minutes de tolérance")
    void tableDefaults() {
        var detail = service.create(table(new BigDecimal("7500"), null), OWNER, "c1");

        assertEquals(CancellationWindow.HOURS_2, detail.cancellationWindow());
        assertEquals(20, detail.depositRate());
        assertEquals(30, detail.lateToleranceMinutes());
    }

    @Test
    @DisplayName("Une table gratuite n'a pas d'acompte : un taux sur un prix nul ne veut rien dire")
    void freeTableHasNoDeposit() {
        var detail = service.create(table(BigDecimal.ZERO, 30), OWNER, "c1");

        assertNull(detail.depositRate());
        assertEquals(0, detail.unitPrice().signum());
    }

    @Test
    @DisplayName("Un taux d'acompte hors des bornes est refusé")
    void depositRateOutOfBoundsIsRefused() {
        assertEquals("OFFER_DEPOSIT_RATE_INVALID",
                assertThrows(BookingException.class,
                        () -> service.create(table(new BigDecimal("7500"), 5), OWNER, "c1")).code());
        assertEquals("OFFER_DEPOSIT_RATE_INVALID",
                assertThrows(BookingException.class,
                        () -> service.create(table(new BigDecimal("7500"), 60), OWNER, "c1")).code());
    }

    @Test
    @DisplayName("Un prix entre 1 et 99 FCFA est refusé, 0 et 100 passent")
    void priceFloorIsEnforced() {
        assertEquals("OFFER_PRICE_TOO_LOW",
                assertThrows(BookingException.class,
                        () -> service.create(activity(new BigDecimal("50")), OWNER, "c1")).code());
        assertEquals(0, service.create(activity(BigDecimal.ZERO), OWNER, "c1").unitPrice().signum());
        assertEquals(new BigDecimal("100.00"),
                service.create(activity(new BigDecimal("100")), OWNER, "c1").unitPrice());
    }

    @Test
    @DisplayName("Un titre trop court est refusé")
    void titleIsValidated() {
        CreateOffer command = new CreateOffer(OfferKind.ACTIVITY, "ab", null, List.of(), PLACE, null,
                new BigDecimal("2500"), null, null, null, null, "CM");
        assertEquals("OFFER_TITLE_INVALID",
                assertThrows(BookingException.class, () -> service.create(command, OWNER, "c1")).code());
    }

    @Test
    @DisplayName("Une image refusée par media-service refuse l'offre entière")
    void invalidMediaRefusesTheOffer() {
        UUID image = UUID.randomUUID();
        doThrow(new BookingException("OFFER_MEDIA_INVALID", "image refusee"))
                .when(mediaClient).requireOwnedImages(anyList(), eq(OWNER));

        CreateOffer command = new CreateOffer(OfferKind.ACTIVITY, "Visite du marche", null, List.of(image),
                PLACE, null, new BigDecimal("2500"), null, null, null, null, "CM");

        assertEquals("OFFER_MEDIA_INVALID",
                assertThrows(BookingException.class, () -> service.create(command, OWNER, "c1")).code());
        verify(offers, never()).save(any());
    }

    @Test
    @DisplayName("Media-service muet refuse l'écriture en 503, jamais à l'aveugle")
    void silentMediaServiceRefusesTheWrite() {
        doThrow(new BookingException("DEPENDENCY_UNAVAILABLE", "muet"))
                .when(mediaClient).requireOwnedImages(anyList(), eq(OWNER));

        CreateOffer command = new CreateOffer(OfferKind.ACTIVITY, "Visite du marche", null,
                List.of(UUID.randomUUID()), PLACE, null, new BigDecimal("2500"), null, null, null, null, "CM");

        assertEquals("DEPENDENCY_UNAVAILABLE",
                assertThrows(BookingException.class, () -> service.create(command, OWNER, "c1")).code());
        verify(offers, never()).save(any());
    }

    // ------------------------------------------------------------------ lieu

    @Test
    @DisplayName("Un lieu publié est accepté, et ses champs sont recopiés sur l'offre")
    void publishedPlaceIsCopied() {
        var detail = service.create(activity(new BigDecimal("2500")), OWNER, "c1");

        assertEquals(PLACE, detail.placeId());
        assertEquals("Hotel du Centre", detail.locationName());
        assertEquals("Bonanjo, Douala", detail.locationAddress());
        assertEquals(4.0469, detail.locationLatitude());
        assertNull(detail.proposedPlaceStatus());
    }

    @Test
    @DisplayName("Un lieu non publié est refusé")
    void unpublishedPlaceIsRefused() {
        when(places.requirePublished(PLACE))
                .thenThrow(new BookingException("OFFER_PLACE_INVALID", "indisponible"));

        assertEquals("OFFER_PLACE_INVALID",
                assertThrows(BookingException.class,
                        () -> service.create(activity(new BigDecimal("2500")), OWNER, "c1")).code());
    }

    @Test
    @DisplayName("Les deux lieux ensemble sont refusés, aucun des deux aussi")
    void exactlyOnePlaceIsRequired() {
        CreateOffer both = new CreateOffer(OfferKind.ACTIVITY, "Visite du marche", null, List.of(), PLACE,
                proposedPlace(), new BigDecimal("2500"), null, null, null, null, "CM");
        assertEquals("OFFER_PLACE_CONFLICT",
                assertThrows(BookingException.class, () -> service.create(both, OWNER, "c1")).code());

        CreateOffer none = new CreateOffer(OfferKind.ACTIVITY, "Visite du marche", null, List.of(), null, null,
                new BigDecimal("2500"), null, null, null, null, "CM");
        assertEquals("OFFER_PLACE_REQUIRED",
                assertThrows(BookingException.class, () -> service.create(none, OWNER, "c1")).code());
    }

    @Test
    @DisplayName("Un lieu proposé : l'offre porte l'adresse, et l'outbox annonce la proposition")
    void proposedPlaceIsAnnounced() {
        CreateOffer command = new CreateOffer(OfferKind.TABLE, "Diner au restaurant", null, List.of(), null,
                proposedPlace(), new BigDecimal("7500"), 20, null, null, null, "CM");

        var detail = service.create(command, OWNER, "c1");

        assertNull(detail.placeId());
        assertEquals("Restaurant du Port", detail.locationName());
        assertEquals(ProposedPlaceStatus.PENDING, detail.proposedPlaceStatus());

        ArgumentCaptor<Map<String, Object>> payload = captor();
        verify(outbox).append(eq("booking.events"), eq("offer.place_proposed"), eq(detail.id().toString()),
                eq("c1"), payload.capture());
        assertEquals("OFFER", payload.getValue().get("subjectType"));
        assertEquals(detail.id().toString(), payload.getValue().get("offerId"));
        assertEquals("Restaurant du Port", payload.getValue().get("name"));
        assertEquals(4.05, payload.getValue().get("latitude"));
    }

    @Test
    @DisplayName("La décision VALIDATED rattache l'offre, REJECTED lui laisse son adresse")
    void placeDecisionsAreApplied() {
        BookableOfferEntity offer = offerWithProposedPlace();
        when(offers.findById(offer.getId())).thenReturn(Optional.of(offer));

        service.applyPlaceDecision(offer.getId(), PLACE, ProposedPlaceStatus.VALIDATED);
        assertEquals(PLACE, offer.getPlaceId());
        assertEquals(ProposedPlaceStatus.VALIDATED, offer.getProposedPlaceStatus());
        assertEquals("Hotel du Centre", offer.getLocationName());

        BookableOfferEntity refused = offerWithProposedPlace();
        when(offers.findById(refused.getId())).thenReturn(Optional.of(refused));
        service.applyPlaceDecision(refused.getId(), null, ProposedPlaceStatus.REJECTED);
        assertNull(refused.getPlaceId());
        assertEquals("Restaurant du Port", refused.getLocationName());
        assertEquals(ProposedPlaceStatus.REJECTED, refused.getProposedPlaceStatus());
    }

    // ------------------------------------------------------------ publication

    @Test
    @DisplayName("Publier sans image ni créneau est refusé, et dit ce qui manque")
    void publishRequiresMediaAndSlot() {
        BookableOfferEntity offer = draftOffer();
        when(offers.findById(offer.getId())).thenReturn(Optional.of(offer));
        when(media.countByOfferId(offer.getId())).thenReturn(0L);
        when(slots.countFutureOpen(eq(offer.getId()), any())).thenReturn(0L);

        BookingException refused = assertThrows(BookingException.class,
                () -> service.publish(offer.getId(), OWNER, "c1"));

        assertEquals("OFFER_PUBLISH_REQUIREMENTS_MISSING", refused.code());
        assertEquals(422, refused.status());
        assertEquals(List.of("MEDIA", "SLOT"), refused.details().get("missing"));
    }

    @Test
    @DisplayName("Publier sans créneau futur et ouvert est refusé, même avec des images")
    void publishRequiresAFutureOpenSlot() {
        BookableOfferEntity offer = draftOffer();
        when(offers.findById(offer.getId())).thenReturn(Optional.of(offer));
        when(media.countByOfferId(offer.getId())).thenReturn(2L);
        when(slots.countFutureOpen(eq(offer.getId()), any())).thenReturn(0L);

        BookingException refused = assertThrows(BookingException.class,
                () -> service.publish(offer.getId(), OWNER, "c1"));
        assertEquals(List.of("SLOT"), refused.details().get("missing"));
    }

    @Test
    @DisplayName("Avec une image et un créneau, la publication passe")
    void publishSucceeds() {
        BookableOfferEntity offer = draftOffer();
        when(offers.findById(offer.getId())).thenReturn(Optional.of(offer));
        when(media.countByOfferId(offer.getId())).thenReturn(1L);
        when(slots.countFutureOpen(eq(offer.getId()), any())).thenReturn(3L);

        assertEquals(OfferStatus.PUBLISHED, service.publish(offer.getId(), OWNER, "c1").status());
        verify(outbox).append(eq("booking.events"), eq("offer.published"), anyString(), eq("c1"), anyMap());
    }

    @Test
    @DisplayName("Le retour en brouillon est refusé dès qu'une réservation existe")
    void unpublishIsRefusedWithBookings() {
        BookableOfferEntity offer = draftOffer();
        offer.publish();
        when(offers.findById(offer.getId())).thenReturn(Optional.of(offer));
        when(bookings.countActiveByOffer(offer.getId())).thenReturn(1L);

        assertEquals("OFFER_LOCKED_AFTER_BOOKINGS",
                assertThrows(BookingException.class, () -> service.unpublish(offer.getId(), OWNER, "c1")).code());
    }

    // --------------------------------------------------- verrous après vente

    @Test
    @DisplayName("Après une réservation, le tarif, les règles et le lieu sont verrouillés")
    void conditionsAreLockedAfterFirstBooking() {
        BookableOfferEntity offer = draftOffer();
        when(offers.findById(offer.getId())).thenReturn(Optional.of(offer));
        when(bookings.countActiveByOffer(offer.getId())).thenReturn(1L);

        UpdateOffer command = new UpdateOffer("Visite du marche", null, null, null, null,
                new BigDecimal("5000"), null, CancellationWindow.MINUTES_30, null, null);

        BookingException refused = assertThrows(BookingException.class,
                () -> service.update(offer.getId(), command, OWNER, "c1"));
        assertEquals("OFFER_LOCKED_AFTER_BOOKINGS", refused.code());
        assertEquals(409, refused.status());
        @SuppressWarnings("unchecked")
        List<String> fields = (List<String>) refused.details().get("fields");
        assertTrue(fields.contains("unitPrice"));
        assertTrue(fields.contains("cancellationWindow"));
    }

    @Test
    @DisplayName("Après une réservation, le titre, la description et les images restent modifiables")
    void titleStaysEditableAfterBookings() {
        BookableOfferEntity offer = draftOffer();
        when(offers.findById(offer.getId())).thenReturn(Optional.of(offer));
        when(bookings.countActiveByOffer(offer.getId())).thenReturn(4L);

        UpdateOffer command = new UpdateOffer("Visite du marche de Douala", "Nouvelle description",
                List.of(), null, null, null, null, null, null, null);

        var detail = service.update(offer.getId(), command, OWNER, "c1");
        assertEquals("Visite du marche de Douala", detail.title());
        assertTrue(detail.hasConfirmedBookings());
    }

    // -------------------------------------------------- statut du partenaire

    @Test
    @DisplayName("Un partenaire suspendu ne crée rien")
    void suspendedPartnerCannotCreate() {
        doThrow(new PartnerStatusException("PARTNER_UNAVAILABLE", "suspendu",
                org.springframework.http.HttpStatus.CONFLICT, java.util.Map.of()))
                .when(partnerStatus).requireWritable(OWNER);

        assertThrows(PartnerStatusException.class,
                () -> service.create(activity(new BigDecimal("2500")), OWNER, "c1"));
        verify(offers, never()).save(any());
    }

    @Test
    @DisplayName("L'offre d'un autre partenaire n'est ni lue ni modifiée")
    void anotherPartnersOfferIsForbidden() {
        BookableOfferEntity offer = draftOffer();
        when(offers.findById(offer.getId())).thenReturn(Optional.of(offer));
        when(partnerStatus.byOwner("owner-2")).thenReturn(Optional.of(projection()));

        assertEquals("OFFER_FORBIDDEN",
                assertThrows(BookingException.class, () -> service.detail(offer.getId(), "owner-2")).code());
    }

    // --------------------------------------------------------------- montants

    @Test
    @DisplayName("Le montant d'une activité est le prix par personne, celui d'une table est l'acompte")
    void amountsFollowTheOfferKind() {
        BookableOfferEntity activity = BookableOfferEntity.draft(PARTNER, OWNER, OfferKind.ACTIVITY,
                "Visite du marche", null, new BigDecimal("2500"), null, null, null, null, "XAF", "CM");
        assertEquals(new BigDecimal("5000.00"), activity.amountFor(2));

        BookableOfferEntity table = BookableOfferEntity.draft(PARTNER, OWNER, OfferKind.TABLE,
                "Diner", null, new BigDecimal("7500"), 20, null, null, null, "XAF", "CM");
        // 7 500 x 2 x 20 % = 3 000
        assertEquals(new BigDecimal("3000.00"), table.amountFor(2));

        BookableOfferEntity cheap = BookableOfferEntity.draft(PARTNER, OWNER, OfferKind.TABLE,
                "Cafe", null, new BigDecimal("300"), 10, null, null, null, "XAF", "CM");
        // 300 x 1 x 10 % = 30, porte au plancher de 100 : un acompte de 30 FCFA
        // ne serait pas encaissable par l'agregateur.
        assertEquals(new BigDecimal("100.00"), cheap.amountFor(1));

        BookableOfferEntity free = BookableOfferEntity.draft(PARTNER, OWNER, OfferKind.TABLE,
                "Table gratuite", null, BigDecimal.ZERO, 20, null, null, null, "XAF", "CM");
        assertEquals(0, free.amountFor(4).signum());
    }

    @Test
    @DisplayName("L'arrondi d'un acompte se fait vers le haut")
    void depositRoundsUp() {
        BookableOfferEntity table = BookableOfferEntity.draft(PARTNER, OWNER, OfferKind.TABLE,
                "Diner", null, new BigDecimal("3333"), 15, null, null, null, "XAF", "CM");
        // 3 333 x 1 x 15 % = 499,95 -> 500, jamais 499 : arrondir vers le bas ferait
        // payer la difference au partenaire.
        assertEquals(new BigDecimal("500.00"), table.amountFor(1));
    }

    // --------------------------------------------------------------- outils

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<Map<String, Object>> captor() {
        return ArgumentCaptor.forClass(Map.class);
    }

    private static PartnerStatusProjection projection() {
        return new PartnerStatusProjection(PARTNER, OWNER, PartnerStatusProjection.APPROVED, Instant.now());
    }

    private static PlaceSummaryClient.PlaceSummary publishedPlace() {
        return new PlaceSummaryClient.PlaceSummary(PLACE, "Hotel du Centre", "Bonanjo, Douala", "Douala",
                "CM", 4.0469, 9.6966, "PUBLISHED");
    }

    private static ProposedPlace proposedPlace() {
        return new ProposedPlace("Restaurant du Port", "Akwa, Douala", "Douala", 4.05, 9.70, null);
    }

    private static CreateOffer activity(BigDecimal price) {
        return new CreateOffer(OfferKind.ACTIVITY, "Visite du marche", "Une visite guidee.", List.of(),
                PLACE, null, price, null, null, null, null, "CM");
    }

    private static CreateOffer table(BigDecimal price, Integer depositRate) {
        return new CreateOffer(OfferKind.TABLE, "Diner au restaurant", null, List.of(), PLACE, null,
                price, depositRate, null, null, null, "CM");
    }

    private static BookableOfferEntity draftOffer() {
        return BookableOfferEntity.draft(PARTNER, OWNER, OfferKind.ACTIVITY, "Visite du marche", null,
                new BigDecimal("2500"), null, null, null, null, "XAF", "CM");
    }

    private static BookableOfferEntity offerWithProposedPlace() {
        BookableOfferEntity offer = BookableOfferEntity.draft(PARTNER, OWNER, OfferKind.TABLE,
                "Diner au restaurant", null, new BigDecimal("7500"), 20, null, null, null, "XAF", "CM");
        offer.proposePlace("Restaurant du Port", "Akwa, Douala", 4.05, 9.70);
        return offer;
    }

    /** Repère les bornes du modèle, pour que leur changement soit un choix. */
    @Test
    void modelBoundsAreStable() {
        assertEquals(5, BookableOfferEntity.MEDIA_MAXIMUM);
        assertEquals(10, BookableOfferEntity.DEPOSIT_RATE_MIN);
        assertEquals(50, BookableOfferEntity.DEPOSIT_RATE_MAX);
        assertEquals(20, BookableOfferEntity.PARTY_SIZE_MAX);
        assertEquals(new BigDecimal("100"), BookableOfferEntity.MINIMUM_PAID_PRICE);
        assertEquals(20, BookableOfferEntity.DEPOSIT_RATE_DEFAULT);
        assertEquals(30, BookableOfferEntity.LATE_TOLERANCE_DEFAULT);
    }
}

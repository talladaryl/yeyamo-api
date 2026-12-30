package com.yeyamo_mobile.api.booking_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.booking_service.application.port.BookingOutboxPort;
import com.yeyamo_mobile.api.booking_service.domain.BookingStatus;
import com.yeyamo_mobile.api.booking_service.infrastructure.client.ParticipantIdentityResolver;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.ActivitySlotEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.ActivitySlotRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingCheckInEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingCheckInRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingHistoryRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.security.BookingQrTokenService;

/**
 * F3.2 - Rejouer la MEME validation ne compte pas deux fois.
 *
 * <p><strong>Ce que cela protege.</strong> L'equipe scanne un QR dans un hall
 * bruyant ; l'appui part deux fois, ou le reseau rend la reponse en double. Sans
 * protection, deux personnes entreraient pour un seul geste -- et la reservation
 * d'une famille de trois serait epuisee par deux appuis.</p>
 *
 * <p><strong>Ce qui fait l'idempotence.</strong> La cle de tentative, fournie par
 * l'ecran de l'equipe, unique par reservation
 * ({@code uk_booking_check_in_idempotency}). Elle est lue AVANT d'ecrire ; l'index
 * unique reste la seconde barriere, pour deux scans vraiment simultanes que le
 * controle applicatif laisserait passer ensemble.</p>
 *
 * <p><strong>Une cle DIFFERENTE n'est pas un rejeu</strong>, et doit compter : deux
 * personnes qui arrivent l'une apres l'autre sont deux validations distinctes.
 * C'est la moitie de la regle que l'on perdrait en rendant tout scan
 * idempotent.</p>
 */
class DoubleScanIsIdempotentTest {

    private static final String OWNER = "owner-1";
    private static final String CUSTOMER = "customer-1";
    /** Trente-deux octets : la longueur minimale exigee par le service. */
    private static final String SECRET = "secret-de-test-pour-les-qr-de-p5!!";

    private final BookingRepository bookings = mock(BookingRepository.class);
    private final ActivitySlotRepository slots = mock(ActivitySlotRepository.class);
    private final BookableOfferRepository offers = mock(BookableOfferRepository.class);
    private final BookingHistoryRepository history = mock(BookingHistoryRepository.class);
    private final BookingOutboxPort outbox = mock(BookingOutboxPort.class);
    private final BookingQrTokenService tokens = new BookingQrTokenService(SECRET);
    private final ParticipantIdentityResolver identities = mock(ParticipantIdentityResolver.class);
    private final BookingCheckInRepository checkIns = mock(BookingCheckInRepository.class);

    private OfferBookingService service;

    @BeforeEach
    void setUp() {
        service = new OfferBookingService(bookings, slots, offers, history, outbox, tokens, identities);
        // F3.2 : le journal est injecte par mutateur, comme en production.
        service.setCheckIns(checkIns);
        when(bookings.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(slots.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        // Par defaut, aucune entree deja enregistree sous une cle quelconque.
        when(checkIns.findByBookingAndKey(any(), any())).thenReturn(Optional.empty());
    }

    private BookingEntity confirmed(int partySize) {
        Instant start = Instant.now().plus(1, ChronoUnit.HOURS);
        ActivitySlotEntity slot = ActivitySlotEntity.create(
                "activity-1", OWNER, start, start.plus(2, ChronoUnit.HOURS), 20,
                new BigDecimal("2500.00"), "XAF");
        BookingEntity booking = BookingEntity.pending("YY-TEST-1", CUSTOMER, slot, partySize);
        booking.confirm();
        when(bookings.findDetailedById(booking.getId())).thenReturn(Optional.of(booking));
        when(bookings.findLocked(booking.getId())).thenReturn(Optional.of(booking));
        when(slots.findById(slot.getId())).thenReturn(Optional.of(slot));
        return booking;
    }

    /** Le point du test : la meme cle, deux fois, une seule entree. */
    @Test
    @DisplayName("La même clé rejouée ne compte qu'une fois")
    void thesameKeyReplayedCountsOnce() {
        BookingEntity booking = confirmed(3);
        String token = service.qrToken(booking.getId(), CUSTOMER);

        var first = service.checkIn(token, booking.getSlot().getId(), 1, "scan-1", OWNER, "c1");
        assertEquals("CHECKED_IN", first.result());
        assertEquals(1, first.checkedInCount());
        assertEquals(2, first.remaining());
        assertEquals(1, first.entered(), "une personne vient d'entrer");

        // Le journal rend desormais l'entree deja enregistree : c'est le rejeu.
        when(checkIns.findByBookingAndKey(booking.getId(), "scan-1"))
                .thenReturn(Optional.of(new BookingCheckInEntity(booking, 1, OWNER, "scan-1")));

        var replay = service.checkIn(token, booking.getSlot().getId(), 1, "scan-1", OWNER, "c1");

        assertEquals("CHECKED_IN", replay.result(), "le rejeu rend le meme resultat");
        /*
         * F3.2. Le rejeu rend le MEME nombre d'entrants que la premiere fois.
         *
         * <p>Sans cela, l'ecran de l'equipe ajoutait a son compteur de session
         * l'entree deja comptee : une camera qui relit le QR pendant l'aller-retour
         * faisait grimper le compteur de la porte, alors meme que la reservation,
         * elle, restait juste.</p>
         */
        assertEquals(1, replay.entered(), "le rejeu annonce la meme entree, pas une de plus");
        assertEquals(1, booking.getCheckedInCount(), "et ne compte pas une personne de plus");
        assertEquals(2, booking.remainingToCheckIn());
        // Une seule entree enregistree, pas deux.
        verify(checkIns).save(any());
    }

    /** Une clé différente est une nouvelle validation, et elle compte. */
    @Test
    @DisplayName("Une clé différente compte : deux arrivées successives")
    void adifferentKeyCounts() {
        BookingEntity booking = confirmed(3);
        String token = service.qrToken(booking.getId(), CUSTOMER);

        service.checkIn(token, booking.getSlot().getId(), 1, "scan-1", OWNER, "c1");
        var second = service.checkIn(token, booking.getSlot().getId(), 1, "scan-2", OWNER, "c1");

        assertEquals("CHECKED_IN", second.result());
        assertEquals(1, second.entered(), "une seule personne entre a cette validation");
        assertEquals(2, booking.getCheckedInCount(), "deux validations distinctes, deux entrees");
        assertEquals(1, booking.remainingToCheckIn());
        assertEquals(BookingStatus.CONFIRMED, booking.getStatus(), "il reste quelqu'un");
    }

    /**
     * Sans cle, le scan est REFUSE (decision de Daryl, F3.2).
     *
     * <p>La premiere version acceptait l'entree sans la journaliser, pour menager un
     * ecran d'equipe non mis a jour. Daryl a tranche l'inverse : le build de
     * l'application part avec cette correction, donc il n'y a pas d'ecran ancien a
     * menager, et laisser le trou ouvert ferait entrer deux personnes pour un seul
     * appui.</p>
     *
     * <p>Le refus est NOMME, pas une exception : le scanner l'affiche et continue.
     * Et surtout, RIEN n'est compte.</p>
     */
    @Test
    @DisplayName("Sans clé, le scan est refusé et rien n'est compté")
    void withoutAkeyTheScanIsRefused() {
        BookingEntity booking = confirmed(2);
        String token = service.qrToken(booking.getId(), CUSTOMER);

        var blank = service.checkIn(token, booking.getSlot().getId(), 1, "   ", OWNER, "c1");
        var missing = service.checkIn(token, booking.getSlot().getId(), 1, null, OWNER, "c1");

        assertEquals("IDEMPOTENCY_KEY_REQUIRED", blank.result());
        assertEquals("IDEMPOTENCY_KEY_REQUIRED", missing.result());
        assertEquals(0, booking.getCheckedInCount(), "aucune entree ne doit etre comptee");
        assertEquals(BookingStatus.CONFIRMED, booking.getStatus());
        verify(checkIns, never()).save(any());
    }

    /**
     * La route EXIGE l'en-tete, et le service le redit.
     *
     * <p>Lu dans la source : un {@code required = false} qui reviendrait sur la route
     * rouvrirait le trou sans qu'aucun test de comportement ne le voie, puisque le
     * service refuserait quand meme -- mais avec un 200 portant un refus, la ou un
     * 400 est plus juste.</p>
     */
    @Test
    @DisplayName("La route exige l'en-tête Idempotency-Key")
    void theRouteRequiresTheHeader() throws java.io.IOException {
        java.nio.file.Path source = java.nio.file.Path.of("src", "main", "java", "com", "yeyamo_mobile",
                "api", "booking_service", "infrastructure", "web", "OfferBookingController.java");
        String body = java.nio.file.Files.readString(source, java.nio.charset.StandardCharsets.UTF_8);

        assertTrue(body.contains("@RequestHeader(\"Idempotency-Key\") String idempotencyKey"),
                "l'en-tete n'est plus exige sur la route de controle a l'entree");
    }

    /** La forme a quatre arguments reste celle d'avant : tout l'effectif entre. */
    @Test
    @DisplayName("La forme sans nombre fait entrer tout le monde, comme avant")
    void thelegacyFormStillChecksInEverybody() {
        BookingEntity booking = confirmed(3);
        String token = service.qrToken(booking.getId(), CUSTOMER);

        var result = service.checkIn(token, booking.getSlot().getId(), OWNER, "c1");

        assertEquals("CHECKED_IN", result.result());
        assertEquals(3, booking.getCheckedInCount());
        assertEquals(3, result.entered(), "les trois entrent d'un seul geste");
        assertEquals(BookingStatus.CHECKED_IN, booking.getStatus());
        assertNotNull(result.checkedInAt());
    }

    /** Une réservation entièrement entrée répond « déjà contrôlé », sans exception. */
    @Test
    @DisplayName("Une réservation déjà complète répond « déjà contrôlé »")
    void afullBookingAnswersAlreadyCheckedIn() {
        BookingEntity booking = confirmed(1);
        String token = service.qrToken(booking.getId(), CUSTOMER);
        service.checkIn(token, booking.getSlot().getId(), 1, "scan-1", OWNER, "c1");

        var again = service.checkIn(token, booking.getSlot().getId(), 1, "scan-2", OWNER, "c1");

        assertEquals("ALREADY_CHECKED_IN", again.result());
        assertEquals(1, booking.getCheckedInCount());
    }

    /** Le journal porte qui a scanné, combien, et quand. */
    @Test
    @DisplayName("Le journal porte qui a scanné, combien et quand")
    void thelogCarriesWhoHowManyAndWhen() {
        BookingEntity booking = confirmed(3);
        String token = service.qrToken(booking.getId(), CUSTOMER);

        service.checkIn(token, booking.getSlot().getId(), 2, "scan-1", OWNER, "c1");

        var captor = org.mockito.ArgumentCaptor.forClass(BookingCheckInEntity.class);
        verify(checkIns).save(captor.capture());
        BookingCheckInEntity logged = captor.getValue();
        assertEquals(2, logged.getPeople());
        assertEquals(OWNER, logged.getScannedBy(), "le compte de l'equipe, jamais celui du client");
        assertNotNull(logged.getScannedAt());
    }
}

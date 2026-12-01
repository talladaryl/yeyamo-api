package com.yeyamo_mobile.api.booking_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.booking_service.application.port.BookingOutboxPort;
import com.yeyamo_mobile.api.booking_service.domain.ActivityType;
import com.yeyamo_mobile.api.booking_service.domain.OfferKind;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.ActivitySlotEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.ActivitySlotRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferEntity;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookableOfferRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingHistoryRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.persistence.BookingRepository;
import com.yeyamo_mobile.api.booking_service.infrastructure.security.BookingQrTokenService;

/**
 * Les paiements fermes : une offre payante se reserve sans acompte (R2 lot B).
 *
 * <p>La V1 ne prend aucun paiement. La decision produit n'est pas « fermer les offres
 * payantes » mais « les reserver sans acompte » : le client reserve, recoit son QR, le
 * partenaire le scanne a l'arrivee, et le reglement se fait sur place.</p>
 *
 * <p>Ce qui doit <strong>rester vrai</strong>, et que ce test verifie explicitement : le
 * montant <em>brut</em> de l'offre ne change pas. Le partenaire continue de le voir dans
 * son editeur et son apercu, et le jour ou les paiements rouvriront, rien n'aura a etre
 * ressaisi. Seul ce que l'acheteur avance tombe a zero.</p>
 */
class PaymentsClosedBookingTests {

    private static final UUID PARTNER = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final String OWNER = "owner-1";
    /** Trente-deux octets au moins : la longueur exigee par le service de QR. */
    private static final String SECRET = "secret-de-test-pour-les-qr-de-p5!!";

    private final BookingRepository bookings = mock(BookingRepository.class);
    private final ActivitySlotRepository slots = mock(ActivitySlotRepository.class);
    private final BookableOfferRepository offers = mock(BookableOfferRepository.class);
    private final BookingHistoryRepository history = mock(BookingHistoryRepository.class);
    private final BookingOutboxPort outbox = mock(BookingOutboxPort.class);
    private final BookingQrTokenService tokens = new BookingQrTokenService(SECRET);

    private OfferBookingService closed;
    private OfferBookingService open;

    @BeforeEach
    void setUp() {
        closed = new OfferBookingService(bookings, slots, offers, history, outbox, tokens, null,
                new PaymentsPolicy(false));
        open = new OfferBookingService(bookings, slots, offers, history, outbox, tokens, null,
                new PaymentsPolicy(true));
        when(bookings.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(slots.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    // ---- La politique elle-meme -----------------------------------------

    @Test
    @DisplayName("Le defaut est FERME : une variable oubliee ne doit pas ouvrir le paiement")
    void theDefaultIsClosed() {
        // `yeyamo.payments.enabled:false` dans l'annotation @Value de PaymentsPolicy.
        // C'est le bon sens de l'erreur : un parcours manquant se voit, un encaissement
        // qu'on ne peut pas honorer ne se voit qu'apres.
        assertEquals(false, new PaymentsPolicy(false).enabled());
        assertEquals(BigDecimal.ZERO.setScale(2), new PaymentsPolicy(false).amountDue(new BigDecimal("9999.00")));
    }

    @Test
    @DisplayName("Un montant nul renvoie zero a deux decimales, pas un ZERO nu")
    void scaleIsKept() {
        // Tout le service compare des montants a deux decimales ; un BigDecimal.ZERO nu
        // ferait echouer les egalites strictes de assertEquals.
        assertEquals(BigDecimal.ZERO.setScale(2), new PaymentsPolicy(true).amountDue(null));
        assertEquals(BigDecimal.ZERO.setScale(2), new PaymentsPolicy(false).amountDue(null));
    }

    // ---- Une activite payante -------------------------------------------

    @Test
    @DisplayName("Activite payante : l'acheteur n'avance rien, mais le prix de l'offre est intact")
    void activityCostsNothingUpFront() {
        BookableOfferEntity activity = offer(OfferKind.ACTIVITY, new BigDecimal("2500"), null);
        ActivitySlotEntity slot = slot(activity);
        when(offers.findById(activity.getId())).thenReturn(Optional.of(activity));

        assertEquals(BigDecimal.ZERO.setScale(2), closed.amountDue(slot, 2),
                "paiements fermes : la reservation est sans acompte");
        assertEquals(new BigDecimal("5000.00"), open.amountDue(slot, 2),
                "paiements ouverts : le prix total, inchange");

        // Le montant BRUT de l'offre n'a pas bouge : c'est celui que le partenaire voit.
        assertEquals(new BigDecimal("5000.00"), activity.amountFor(2),
                "amountFor reste le montant brut de l'offre, quelle que soit la politique");
    }

    // ---- Une table avec acompte -----------------------------------------

    @Test
    @DisplayName("Table avec acompte : l'acompte tombe a zero, le taux de l'offre est intact")
    void tableDepositFallsToZero() {
        BookableOfferEntity table = offer(OfferKind.TABLE, new BigDecimal("7500"), 20);
        ActivitySlotEntity slot = slot(table);
        when(offers.findById(table.getId())).thenReturn(Optional.of(table));

        assertEquals(BigDecimal.ZERO.setScale(2), closed.amountDue(slot, 2));
        assertEquals(new BigDecimal("3000.00"), open.amountDue(slot, 2));
        assertEquals(Integer.valueOf(20), table.getDepositRate(),
                "le taux d'acompte de l'offre n'est pas efface : il resservira en V1.1");
    }

    // ---- Un creneau d'avant P5, sans offre -------------------------------

    @Test
    @DisplayName("Creneau sans offre : la seconde source de montant est couverte aussi")
    void legacySlotWithoutOfferIsCoveredToo() {
        // Deux sources de montant existent : l'offre, et le prix unitaire du creneau quand
        // il n'a pas d'offre (les creneaux d'avant P5). Mettre la decision dans l'entite
        // BookableOfferEntity n'aurait couvert que la premiere -- c'est la raison d'etre de
        // PaymentsPolicy.
        ActivitySlotEntity legacy = ActivitySlotEntity.create("activite-libre", OWNER,
                Instant.now().plusSeconds(86_400), Instant.now().plusSeconds(93_600), 10,
                new BigDecimal("1000.00"), "XAF");

        assertEquals(BigDecimal.ZERO.setScale(2), closed.amountDue(legacy, 3));
        assertEquals(new BigDecimal("3000.00"), open.amountDue(legacy, 3));
    }

    @Test
    @DisplayName("Les deux politiques ne donnent pas le meme resultat : le test prouve quelque chose")
    void theTwoPoliciesDiffer() {
        // Garde-fou contre un test qui passerait pour la mauvaise raison -- par exemple si
        // amountDue renvoyait zero dans les deux cas a cause d'un mock mal arme.
        ActivitySlotEntity legacy = ActivitySlotEntity.create("activite-libre", OWNER,
                Instant.now().plusSeconds(86_400), Instant.now().plusSeconds(93_600), 10,
                new BigDecimal("1000.00"), "XAF");
        assertNotEquals(closed.amountDue(legacy, 1), open.amountDue(legacy, 1));
    }

    // ---- Fabriques ------------------------------------------------------
    //
    // Memes formes que celles d'OfferBookingServiceTests, deliberement : deux fabriques
    // divergentes pour la meme entite finissent par tester deux objets differents.

    private static BookableOfferEntity offer(OfferKind kind, BigDecimal unitPrice, Integer depositRate) {
        return BookableOfferEntity.draft(PARTNER, OWNER, kind, "Offre de test", null, unitPrice,
                depositRate, null, null, null, "XAF", "CM");
    }

    private static ActivitySlotEntity slot(BookableOfferEntity offer) {
        ActivitySlotEntity slot = ActivitySlotEntity.create(offer.getId().toString(),
                ActivityType.ACTIVITY, OWNER, Instant.now().plusSeconds(86_400),
                Instant.now().plusSeconds(93_600), 10, offer.getUnitPrice().signum() > 0,
                offer.getUnitPrice(), "XAF", "CM", null);
        slot.attachOffer(offer.getId());
        return slot;
    }
}

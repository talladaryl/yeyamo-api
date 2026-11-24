package com.yeyamo_mobile.api.payment_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.payment_service.domain.PaymentAttemptStatus;
import com.yeyamo_mobile.api.payment_service.infrastructure.aggregator.AggregatorPaymentStatus;
import com.yeyamo_mobile.api.payment_service.infrastructure.persistence.PaymentAttemptEntity;
import com.yeyamo_mobile.api.payment_service.infrastructure.persistence.PaymentAttemptRepository;

/**
 * Les regles d'application d'un statut relu.
 *
 * <p>Aucun appel reseau : le statut est fourni directement, comme
 * {@code readStatus} le rendrait.</p>
 */
class AggregatorStatusApplierTest {

    private static final String REFERENCE = "ref-12345";
    private static final UUID SOURCE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private PaymentAttemptRepository attempts;
    private PaymentEventPublisher events;
    private AggregatorStatusApplier applier;

    @BeforeEach
    void setup() {
        attempts = mock(PaymentAttemptRepository.class);
        events = mock(PaymentEventPublisher.class);
        when(attempts.save(any(PaymentAttemptEntity.class))).thenAnswer(call -> call.getArgument(0));
        applier = new AggregatorStatusApplier(attempts, events);
    }

    /** Une tentative initiee il y a `minutesAgo` minutes. */
    private PaymentAttemptEntity attempt(int minutesAgo) {
        PaymentAttemptEntity entity = PaymentAttemptEntity.initiated(REFERENCE, "txn-1", "TICKET_ORDER",
                SOURCE_ID, new BigDecimal("15000"), "XAF", "ticket:" + SOURCE_ID + ":authorize");
        setCreatedAt(entity, Instant.now().minusSeconds(minutesAgo * 60L));
        return entity;
    }

    /** `createdAt` est pose par la fabrique : on le recule par reflexion. */
    private void setCreatedAt(PaymentAttemptEntity entity, Instant when) {
        try {
            java.lang.reflect.Field field = PaymentAttemptEntity.class.getDeclaredField("createdAt");
            field.setAccessible(true);
            field.set(entity, when);
        } catch (ReflectiveOperationException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private AggregatorPaymentStatus status(AggregatorPaymentStatus.State state, String amount, String currency) {
        return new AggregatorPaymentStatus(state, REFERENCE,
                amount == null ? null : new BigDecimal(amount), currency, null, null);
    }

    // ---- SUCCESS ---------------------------------------------------------

    @Test
    void aMatchingSuccessConfirmsAndPublishes() {
        PaymentAttemptEntity entity = attempt(1);

        AggregatorStatusApplier.Outcome outcome = applier.apply(entity,
                new AggregatorPaymentStatus(AggregatorPaymentStatus.State.SUCCESS, REFERENCE,
                        new BigDecimal("15000"), "XAF", new BigDecimal("150"), new BigDecimal("14850")),
                "corr-1");

        assertEquals(AggregatorStatusApplier.Outcome.CONFIRMED, outcome);
        assertEquals(PaymentAttemptStatus.SUCCESS, entity.getStatus());
        // Les frais annonces par l'agregateur sont conserves tels quels : ils
        // serviront au versement au partenaire.
        assertEquals(0, new BigDecimal("150").compareTo(entity.getProviderFee()));
        assertEquals(0, new BigDecimal("14850").compareTo(entity.getProviderNetAmount()));
        verify(events).publishAuthorized(entity, "corr-1");
    }

    @Test
    void aDifferentAmountGivesMismatchAndNoSuccessEvent() {
        PaymentAttemptEntity entity = attempt(1);

        AggregatorStatusApplier.Outcome outcome =
                applier.apply(entity, status(AggregatorPaymentStatus.State.SUCCESS, "9000", "XAF"), "corr-1");

        assertEquals(AggregatorStatusApplier.Outcome.MISMATCH, outcome);
        assertEquals(PaymentAttemptStatus.MISMATCH, entity.getStatus());
        // Le point essentiel : surtout pas de billet.
        verify(events, never()).publishAuthorized(any(), anyString());
        verify(events, never()).publishFailed(any(), anyString(), anyString());
    }

    @Test
    void aDifferentCurrencyGivesMismatch() {
        PaymentAttemptEntity entity = attempt(1);
        assertEquals(AggregatorStatusApplier.Outcome.MISMATCH,
                applier.apply(entity, status(AggregatorPaymentStatus.State.SUCCESS, "15000", "XOF"), null));
    }

    @Test
    void aMissingFieldIsNotADiscrepancy() {
        // La forme du statut n'est pas documentee : une devise absente ne doit
        // pas transformer un paiement valide en MISMATCH.
        PaymentAttemptEntity entity = attempt(1);

        assertEquals(AggregatorStatusApplier.Outcome.CONFIRMED,
                applier.apply(entity, status(AggregatorPaymentStatus.State.SUCCESS, null, null), null));
    }

    // ---- FAILED ----------------------------------------------------------

    @Test
    void aFailureIsPublishedSoTheSeatComesBack() {
        PaymentAttemptEntity entity = attempt(1);

        assertEquals(AggregatorStatusApplier.Outcome.FAILED,
                applier.apply(entity, status(AggregatorPaymentStatus.State.FAILED, null, null), "corr-1"));

        assertEquals(PaymentAttemptStatus.FAILED, entity.getStatus());
        verify(events).publishFailed(entity, "PAYMENT_DECLINED", "corr-1");
    }

    // ---- HOLD ------------------------------------------------------------

    @Test
    void aHoldPublishesNothingAtAll() {
        PaymentAttemptEntity entity = attempt(1);

        assertEquals(AggregatorStatusApplier.Outcome.HELD,
                applier.apply(entity, status(AggregatorPaymentStatus.State.HOLD, null, null), null));

        assertEquals(PaymentAttemptStatus.HOLD, entity.getStatus());
        // Ni succes ni echec : l'un delivrerait un billet non paye, l'autre
        // libererait une place dont l'argent est bloque.
        verifyNoInteractions(events);
    }

    @Test
    void aHoldNeverExpires() {
        // Deux heures apres l'initiation, bien au-dela des trente minutes.
        PaymentAttemptEntity entity = attempt(120);
        applier.apply(entity, status(AggregatorPaymentStatus.State.HOLD, null, null), null);
        assertEquals(PaymentAttemptStatus.HOLD, entity.getStatus());

        // Et une relecture illisible ne l'expire pas davantage.
        assertEquals(AggregatorStatusApplier.Outcome.UNCHANGED,
                applier.apply(entity, AggregatorPaymentStatus.unknown(REFERENCE), null));
        assertEquals(PaymentAttemptStatus.HOLD, entity.getStatus());
        verifyNoInteractions(events);
    }

    // ---- PENDING et UNKNOWN ----------------------------------------------

    @Test
    void pendingChangesNothingBeforeThirtyMinutes() {
        PaymentAttemptEntity entity = attempt(5);

        assertEquals(AggregatorStatusApplier.Outcome.UNCHANGED,
                applier.apply(entity, status(AggregatorPaymentStatus.State.PENDING, null, null), null));

        assertEquals(PaymentAttemptStatus.INITIATED, entity.getStatus());
        verifyNoInteractions(events);
    }

    @Test
    void anUnreadableStatusChangesNothing() {
        PaymentAttemptEntity entity = attempt(5);

        assertEquals(AggregatorStatusApplier.Outcome.UNCHANGED,
                applier.apply(entity, AggregatorPaymentStatus.unknown(REFERENCE), null));

        assertEquals(PaymentAttemptStatus.INITIATED, entity.getStatus());
        verifyNoInteractions(events);
    }

    // ---- Expiration ------------------------------------------------------

    @Test
    void stillPendingAfterThirtyMinutesExpires() {
        PaymentAttemptEntity entity = attempt(31);

        assertEquals(AggregatorStatusApplier.Outcome.EXPIRED,
                applier.apply(entity, status(AggregatorPaymentStatus.State.PENDING, null, null), "corr-1"));

        assertEquals(PaymentAttemptStatus.EXPIRED, entity.getStatus());
        // L'evenement d'echec est ce qui rend la place au stock.
        verify(events).publishFailed(entity, "PAYMENT_EXPIRED", "corr-1");
    }

    @Test
    void anUnreadableStatusAlsoExpiresAfterThirtyMinutes() {
        PaymentAttemptEntity entity = attempt(45);

        assertEquals(AggregatorStatusApplier.Outcome.EXPIRED,
                applier.apply(entity, AggregatorPaymentStatus.unknown(REFERENCE), null));
        verify(events).publishFailed(eq(entity), eq("PAYMENT_EXPIRED"), any());
    }

    // ---- Transitions depuis un etat terminal -----------------------------

    @Test
    void aLateSuccessAfterExpiryBecomesRefundRequired() {
        PaymentAttemptEntity entity = attempt(45);
        applier.apply(entity, AggregatorPaymentStatus.unknown(REFERENCE), null);
        assertEquals(PaymentAttemptStatus.EXPIRED, entity.getStatus());

        AggregatorStatusApplier.Outcome outcome =
                applier.apply(entity, status(AggregatorPaymentStatus.State.SUCCESS, "15000", "XAF"), "corr-2");

        // Ce n'est pas un MISMATCH : le paiement est bon, c'est le service qui
        // ne l'est plus. L'argent est pris, la place est partie.
        assertEquals(AggregatorStatusApplier.Outcome.REFUND_REQUIRED, outcome);
        assertEquals(PaymentAttemptStatus.REFUND_REQUIRED, entity.getStatus());
        verify(events, never()).publishAuthorized(any(), anyString());
    }

    @Test
    void aFailureAfterASuccessIsRefused() {
        PaymentAttemptEntity entity = attempt(1);
        applier.apply(entity, status(AggregatorPaymentStatus.State.SUCCESS, "15000", "XAF"), null);

        assertEquals(AggregatorStatusApplier.Outcome.REFUSED,
                applier.apply(entity, status(AggregatorPaymentStatus.State.FAILED, null, null), null));

        // L'etat ne recule pas : le billet est deja emis.
        assertEquals(PaymentAttemptStatus.SUCCESS, entity.getStatus());
    }

    @Test
    void aReplayedSuccessDoesNotPublishTwice() {
        PaymentAttemptEntity entity = attempt(1);
        applier.apply(entity, status(AggregatorPaymentStatus.State.SUCCESS, "15000", "XAF"), null);

        assertEquals(AggregatorStatusApplier.Outcome.REFUSED,
                applier.apply(entity, status(AggregatorPaymentStatus.State.SUCCESS, "15000", "XAF"), null));

        verify(events).publishAuthorized(any(), any());
    }

    // ---- REFUNDED --------------------------------------------------------

    @Test
    void aRefundIsTheOnlyTransitionAllowedFromSuccess() {
        PaymentAttemptEntity entity = attempt(1);
        applier.apply(entity, status(AggregatorPaymentStatus.State.SUCCESS, "15000", "XAF"), null);

        AggregatorStatusApplier.Outcome outcome =
                applier.apply(entity, status(AggregatorPaymentStatus.State.REFUNDED, "15000", "XAF"), "corr-3");

        assertEquals(AggregatorStatusApplier.Outcome.REFUND_REQUIRED, outcome);
        assertEquals(PaymentAttemptStatus.REFUND_REQUIRED, entity.getStatus());
        // Aucune annulation automatique en V1 : un billet deja scanne a
        // l'entree ne se repare pas.
    }

    @Test
    void aRefundBeforeAnySuccessIsRecordedWithoutAlert() {
        PaymentAttemptEntity entity = attempt(1);

        assertEquals(AggregatorStatusApplier.Outcome.REFUND_REQUIRED,
                applier.apply(entity, status(AggregatorPaymentStatus.State.REFUNDED, null, null), null));

        assertEquals(PaymentAttemptStatus.REFUND_REQUIRED, entity.getStatus());
        verifyNoInteractions(events);
    }
}

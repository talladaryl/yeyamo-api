package com.yeyamo_mobile.api.payment_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.payment_service.application.port.PaymentOutboxPort;
import com.yeyamo_mobile.api.payment_service.application.port.PaymentProviderPort;
import com.yeyamo_mobile.api.payment_service.domain.PaymentSourceType;
import com.yeyamo_mobile.api.payment_service.infrastructure.persistence.PaymentEntity;
import com.yeyamo_mobile.api.payment_service.infrastructure.persistence.PaymentRepository;
import com.yeyamo_mobile.api.payment_service.infrastructure.persistence.RefundRepository;

/**
 * La meme cle d'idempotence ne declenche qu'un seul paiement.
 *
 * <p>C'est la garantie que X7 demande de verifier : un double appui sur
 * « Payer », ou un rejeu de la commande Kafka, ne doit pas debiter deux fois.
 * Le mecanisme existait deja — {@code payments.idempotency_key} est
 * {@code NOT NULL UNIQUE} depuis {@code V1__payment_schema.sql:5}, et
 * {@code authorize} consulte la cle <strong>avant</strong> d'appeler
 * l'agregateur. Ces tests le fixent.</p>
 */
class IdempotentAuthorizationTest {

    private static final String KEY = "ticket:22222222-2222-2222-2222-222222222222:authorize";
    private static final UUID SOURCE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private PaymentRepository payments;
    private RefundRepository refunds;
    private PaymentProviderPort provider;
    private PaymentOutboxPort outbox;
    private PaymentApplicationService service;

    @BeforeEach
    void setup() {
        payments = mock(PaymentRepository.class);
        refunds = mock(RefundRepository.class);
        provider = mock(PaymentProviderPort.class);
        outbox = mock(PaymentOutboxPort.class);
        when(provider.name()).thenReturn("hr-skills-pay");
        when(payments.save(any(PaymentEntity.class))).thenAnswer(call -> call.getArgument(0));
        service = new PaymentApplicationService(payments, refunds, provider, outbox);
    }

    private PaymentCommands.Authorize command() {
        return new PaymentCommands.Authorize(UUID.randomUUID(), PaymentSourceType.TICKET_ORDER,
                SOURCE_ID, "user-1", "partner-1", new BigDecimal("15000"), "XAF", KEY, "corr-1");
    }

    @Test
    void theSameKeyReturnsTheSamePaymentWithoutCallingTheAggregator() {
        PaymentEntity already = PaymentEntity.pending(PaymentSourceType.TICKET_ORDER, SOURCE_ID,
                UUID.randomUUID(), "user-1", new BigDecimal("15000"), "XAF", "hr-skills-pay", KEY);
        when(payments.findByIdempotencyKey(KEY)).thenReturn(Optional.of(already));

        PaymentEntity result = service.authorize(command());

        assertSame(already, result);
        // Le point essentiel : aucun appel sortant, donc aucun second debit.
        verify(provider, never()).authorize(any());
        verify(payments, never()).save(any(PaymentEntity.class));
    }

    @Test
    void aBlankKeyIsRefusedBeforeAnything() {
        PaymentCommands.Authorize noKey = new PaymentCommands.Authorize(UUID.randomUUID(),
                PaymentSourceType.TICKET_ORDER, SOURCE_ID, "user-1", "partner-1",
                new BigDecimal("15000"), "XAF", "  ", "corr-1");

        org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                () -> service.authorize(noKey));
        verify(provider, never()).authorize(any());
    }

    @Test
    void anAlreadyPaidSourceIsNotPaidTwiceEvenWithANewKey() {
        // Deuxieme garde, independante de la cle : la source elle-meme ne peut
        // porter qu'un paiement (uk_payments_source, V6:11).
        PaymentEntity already = PaymentEntity.pending(PaymentSourceType.TICKET_ORDER, SOURCE_ID,
                UUID.randomUUID(), "user-1", new BigDecimal("15000"), "XAF", "hr-skills-pay",
                "une-autre-cle");
        when(payments.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());
        when(payments.findBySourceTypeAndSourceId(PaymentSourceType.TICKET_ORDER, SOURCE_ID))
                .thenReturn(Optional.of(already));

        PaymentEntity result = service.authorize(command());

        assertSame(already, result);
        verify(provider, never()).authorize(any());
    }

    @Test
    void theAmountIsTheOneGivenByTheCommandNotTheClient() {
        when(payments.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());
        when(payments.findBySourceTypeAndSourceId(any(), any())).thenReturn(Optional.empty());
        when(provider.authorize(any())).thenReturn(new PaymentProviderPort.ProviderResult(
                PaymentProviderPort.Outcome.PENDING, "provider-1", null));

        PaymentEntity created = service.authorize(command());

        // Le montant vient de la commande, qui est construite par ticket-service
        // depuis le prix du type de billet (`OrderService:92`). La requete REST
        // du mobile ne porte aucun champ montant (`UserTicketController:212`).
        //
        // Comparaison par valeur : `PaymentEntity.pending` normalise a deux
        // decimales (`15000.00`), et c'est `HrSkillsPayClient:73` qui arrondit
        // a l'entier avant l'envoi, comme l'exige le XAF.
        assertEquals(0, new BigDecimal("15000").compareTo(created.getAmount()),
                "montant attendu 15000, obtenu " + created.getAmount());
        assertEquals("XAF", created.getCurrency());
        verify(provider, times(1)).authorize(any());
    }
}

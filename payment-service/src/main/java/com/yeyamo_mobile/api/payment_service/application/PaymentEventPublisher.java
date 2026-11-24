package com.yeyamo_mobile.api.payment_service.application;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.yeyamo_mobile.api.payment_service.application.port.PaymentOutboxPort;
import com.yeyamo_mobile.api.payment_service.infrastructure.persistence.PaymentAttemptEntity;

/**
 * Publie le resultat d'un paiement vers les services demandeurs.
 *
 * <p>Deux evenements seulement, sur {@code payment.events} :
 * {@code payment.authorized} et {@code payment.failed}. ticket-service les
 * consomme pour emettre le billet ou rendre la place.</p>
 *
 * <p>Extrait de {@code HrSkillsPayService}, ou ces deux methodes etaient
 * privees : {@code AggregatorStatusApplier} et la reconciliation en ont besoin
 * aussi, et les dupliquer ferait diverger le contrat d'evenement.</p>
 *
 * <p>La charge utile ne porte <strong>jamais</strong> de numero de telephone.</p>
 */
@Service
public class PaymentEventPublisher {

    private final PaymentOutboxPort outbox;

    public PaymentEventPublisher(PaymentOutboxPort outbox) {
        this.outbox = Objects.requireNonNull(outbox, "PaymentOutboxPort est requis");
    }

    /** Paiement confirme : le service demandeur peut delivrer. */
    public void publishAuthorized(PaymentAttemptEntity attempt, String correlationId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sourceType", attempt.getSourceService());
        payload.put("sourceId", attempt.getSourceId().toString());
        payload.put("paymentId", attempt.getReference());
        payload.put("amount", attempt.getAmount());
        payload.put("currency", attempt.getCurrency());
        outbox.append("payment.authorized", attempt.getSourceId().toString(),
                correlation(correlationId), payload);
    }

    /**
     * Paiement echoue ou abandonne : le service demandeur rend la place.
     *
     * @param reason un code, pas une phrase : le mobile le traduit
     *        ({@code src/services/api/errors.ts})
     */
    public void publishFailed(PaymentAttemptEntity attempt, String reason, String correlationId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sourceType", attempt.getSourceService());
        payload.put("sourceId", attempt.getSourceId().toString());
        payload.put("reason", reason != null ? reason : "PAYMENT_DECLINED");
        outbox.append("payment.failed", attempt.getSourceId().toString(),
                correlation(correlationId), payload);
    }

    private String correlation(String correlationId) {
        return correlationId != null && !correlationId.isBlank()
                ? correlationId
                : UUID.randomUUID().toString();
    }
}

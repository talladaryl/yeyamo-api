package com.yeyamo_mobile.api.payment_service.application;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.yeyamo_mobile.api.payment_service.domain.PaymentAttemptStatus;
import com.yeyamo_mobile.api.payment_service.infrastructure.aggregator.AggregatorPaymentStatus;
import com.yeyamo_mobile.api.payment_service.infrastructure.persistence.PaymentAttemptEntity;
import com.yeyamo_mobile.api.payment_service.infrastructure.persistence.PaymentAttemptRepository;

/**
 * Applique un statut <strong>relu aupres de l'agregateur</strong>.
 *
 * <p>Un seul endroit decide d'un changement d'etat, et il part toujours d'une
 * lecture authentifiee. Le corps d'un webhook n'est <strong>jamais</strong> la
 * source de verite : il arrive par un canal public et sa forme n'est pas
 * documentee. Le webhook ne sert qu'a dire « regarde ce paiement maintenant »,
 * et la reconciliation fait la meme chose sans lui.</p>
 *
 * <p>C'est pourquoi le meme code sert les deux chemins : une divergence entre
 * eux serait un bogue impossible a reproduire.</p>
 */
@Service
public class AggregatorStatusApplier {

    private static final Logger log = LoggerFactory.getLogger(AggregatorStatusApplier.class);

    /**
     * Au-dela, un paiement sans reponse definitive est abandonne.
     *
     * <p>L'operateur Mobile Money echoue de lui-meme au bout de dix minutes.
     * Trente laissent trois fois cette marge : si rien n'est venu, rien ne
     * viendra.</p>
     */
    static final Duration ABANDON_AFTER = Duration.ofMinutes(30);

    private final PaymentAttemptRepository attempts;
    private final PaymentEventPublisher events;

    public AggregatorStatusApplier(PaymentAttemptRepository attempts, PaymentEventPublisher events) {
        this.attempts = Objects.requireNonNull(attempts, "PaymentAttemptRepository est requis");
        this.events = Objects.requireNonNull(events, "PaymentEventPublisher est requis");
    }

    /** Ce que l'application du statut a produit, pour le journal et les tests. */
    public enum Outcome {
        /** Rien n'a change : statut illisible, encore en attente, ou deja a jour. */
        UNCHANGED,
        CONFIRMED,
        FAILED,
        HELD,
        MISMATCH,
        EXPIRED,
        REFUND_REQUIRED,
        /** Une transition interdite a ete refusee. */
        REFUSED
    }

    /**
     * Applique le statut relu a une tentative.
     *
     * @param attempt la tentative enregistree
     * @param status ce que l'agregateur vient de dire
     * @param correlationId pour relier les journaux, peut etre nul
     */
    @Transactional
    public Outcome apply(PaymentAttemptEntity attempt, AggregatorPaymentStatus status, String correlationId) {
        Objects.requireNonNull(attempt, "attempt");
        Objects.requireNonNull(status, "status");

        // Statut illisible : la reconciliation repassera. Sauf si le paiement
        // traine depuis trop longtemps, auquel cas on tranche.
        if (status.isUnreadable() || status.state() == AggregatorPaymentStatus.State.PENDING) {
            return abandonIfTooOld(attempt, correlationId);
        }

        // Garde de transition. Depuis un etat terminal, seul le remboursement
        // est permis : un succes qui arriverait apres un echec, ou l'inverse,
        // est un signal a regarder, pas un etat a ecrire.
        if (attempt.isTerminal() && status.state() != AggregatorPaymentStatus.State.REFUNDED) {
            return refuseTransition(attempt, status, correlationId);
        }

        return switch (status.state()) {
            case SUCCESS -> confirm(attempt, status, correlationId);
            case FAILED -> fail(attempt, status, correlationId);
            case HOLD -> hold(attempt, correlationId);
            case REFUNDED -> refunded(attempt, status, correlationId);
            default -> Outcome.UNCHANGED;
        };
    }

    // ---- SUCCESS ---------------------------------------------------------

    /**
     * Succes : le montant et la devise relus doivent correspondre.
     *
     * <p>Sans cette verification, une reference confondue cote agregateur
     * delivrerait un billet paye par quelqu'un d'autre, ou pour un autre
     * montant.</p>
     */
    private Outcome confirm(PaymentAttemptEntity attempt, AggregatorPaymentStatus status, String correlationId) {
        String discrepancy = discrepancyOf(attempt, status);
        if (discrepancy != null) {
            attempt.markMismatch(discrepancy);
            attempts.save(attempt);
            // Les libelles de champ, jamais les valeurs relues.
            log.error("event=PAYMENT_STATUS_MISMATCH reference={} sourceType={} sourceId={} fields={} "
                    + "correlationId={} action=MANUAL_REVIEW_REQUIRED",
                    attempt.getReference(), attempt.getSourceService(), attempt.getSourceId(),
                    discrepancy, correlationId);
            return Outcome.MISMATCH;
        }

        attempt.recordProviderAmounts(status.fee(), status.netAmount());
        attempt.markSuccess();
        attempts.save(attempt);
        events.publishAuthorized(attempt, correlationId);
        log.info("event=PAYMENT_CONFIRMED reference={} sourceType={} sourceId={}",
                attempt.getReference(), attempt.getSourceService(), attempt.getSourceId());
        return Outcome.CONFIRMED;
    }

    /**
     * Les champs qui ne concordent pas, ou {@code null} si tout concorde.
     *
     * <p>Un champ **absent** de la reponse n'est pas une discordance : la forme
     * du statut n'est pas documentee, et refuser un paiement parce que
     * l'agregateur n'a pas renvoye la devise serait une regression. Seule une
     * valeur presente et differente compte.</p>
     */
    private String discrepancyOf(PaymentAttemptEntity attempt, AggregatorPaymentStatus status) {
        StringBuilder fields = new StringBuilder();
        BigDecimal readAmount = status.amount();
        if (readAmount != null && attempt.getAmount() != null
                && readAmount.compareTo(attempt.getAmount()) != 0) {
            fields.append("amount");
        }
        String readCurrency = status.currency();
        if (readCurrency != null && attempt.getCurrency() != null
                && !readCurrency.trim().equalsIgnoreCase(attempt.getCurrency().trim())) {
            if (fields.length() > 0) fields.append(',');
            fields.append("currency");
        }
        String readReference = status.reference();
        if (readReference != null && attempt.getReference() != null
                && !readReference.trim().equals(attempt.getReference().trim())) {
            if (fields.length() > 0) fields.append(',');
            fields.append("reference");
        }
        return fields.length() == 0 ? null : fields.toString();
    }

    // ---- FAILED ----------------------------------------------------------

    private Outcome fail(PaymentAttemptEntity attempt, AggregatorPaymentStatus status, String correlationId) {
        attempt.recordProviderAmounts(status.fee(), status.netAmount());
        attempt.markFailed("Paiement refuse par l'operateur");
        attempts.save(attempt);
        // L'evenement d'echec libere la place cote ticket-service.
        events.publishFailed(attempt, "PAYMENT_DECLINED", correlationId);
        log.info("event=PAYMENT_FAILED reference={} sourceType={} sourceId={}",
                attempt.getReference(), attempt.getSourceService(), attempt.getSourceId());
        return Outcome.FAILED;
    }

    // ---- HOLD ------------------------------------------------------------

    /**
     * Blocage pour conformite : <strong>aucun evenement</strong>, et jamais
     * d'expiration.
     *
     * <p>Ni succes ni echec : publier l'un ou l'autre delivrerait un billet non
     * paye, ou libererait une place dont l'argent est bloque. Une enquete
     * humaine tranche. C'est la seule raison pour laquelle
     * {@code abandonIfTooOld} ne touche pas cet etat.</p>
     */
    private Outcome hold(PaymentAttemptEntity attempt, String correlationId) {
        if (attempt.getStatus() == PaymentAttemptStatus.HOLD) return Outcome.UNCHANGED;
        attempt.markHold("Transaction retenue par la conformite de l'agregateur");
        attempts.save(attempt);
        log.error("event=PAYMENT_AML_HOLD reference={} sourceType={} sourceId={} amount={} {} "
                + "correlationId={} action=MANUAL_INVESTIGATION_REQUIRED",
                attempt.getReference(), attempt.getSourceService(), attempt.getSourceId(),
                attempt.getAmount(), attempt.getCurrency(), correlationId);
        return Outcome.HELD;
    }

    // ---- REFUNDED --------------------------------------------------------

    /**
     * Remboursement constate chez l'agregateur.
     *
     * <p>Seule transition autorisee depuis un etat terminal. Si un billet ou
     * une reservation a deja ete emis — c'est-a-dire si le paiement etait
     * {@code SUCCESS} —, une annulation humaine est necessaire :
     * <strong>aucune annulation automatique en V1</strong>, parce qu'annuler un
     * billet deja scanne a l'entree d'un evenement ne se repare pas.</p>
     */
    private Outcome refunded(PaymentAttemptEntity attempt, AggregatorPaymentStatus status, String correlationId) {
        boolean itemWasIssued = attempt.getStatus() == PaymentAttemptStatus.SUCCESS;

        attempt.recordProviderAmounts(status.fee(), status.netAmount());
        attempt.markRefundRequired("Remboursement constate chez l'agregateur");
        attempts.save(attempt);

        if (itemWasIssued) {
            log.error("event=PAYMENT_REFUNDED_WITH_ISSUED_ITEM reference={} sourceType={} sourceId={} "
                    + "amount={} {} correlationId={} action=MANUAL_CANCELLATION_REQUIRED",
                    attempt.getReference(), attempt.getSourceService(), attempt.getSourceId(),
                    attempt.getAmount(), attempt.getCurrency(), correlationId);
        } else {
            log.warn("event=PAYMENT_REFUNDED reference={} sourceType={} sourceId={}",
                    attempt.getReference(), attempt.getSourceService(), attempt.getSourceId());
        }
        return Outcome.REFUND_REQUIRED;
    }

    // ---- Expiration ------------------------------------------------------

    /**
     * Abandonne un paiement qui traine depuis plus de trente minutes.
     *
     * <p>{@code HOLD} en est exclu : un blocage de conformite peut durer des
     * jours, et l'expirer libererait une place dont l'argent est retenu.</p>
     */
    private Outcome abandonIfTooOld(PaymentAttemptEntity attempt, String correlationId) {
        if (attempt.isTerminal() || attempt.getStatus() == PaymentAttemptStatus.HOLD) {
            return Outcome.UNCHANGED;
        }
        Instant createdAt = attempt.getCreatedAt();
        if (createdAt == null || Instant.now().isBefore(createdAt.plus(ABANDON_AFTER))) {
            return Outcome.UNCHANGED;
        }

        attempt.markExpired();
        attempts.save(attempt);
        events.publishFailed(attempt, "PAYMENT_EXPIRED", correlationId);
        log.warn("event=PAYMENT_EXPIRED reference={} sourceType={} sourceId={} initiatedAt={} "
                + "correlationId={} (aucune confirmation apres {} minutes)",
                attempt.getReference(), attempt.getSourceService(), attempt.getSourceId(),
                createdAt, correlationId, ABANDON_AFTER.toMinutes());
        return Outcome.EXPIRED;
    }

    // ---- Transition refusee ----------------------------------------------

    /**
     * Une transition depuis un etat terminal.
     *
     * <p>Un {@code SUCCESS} qui arrive apres {@code EXPIRED} est le cas le plus
     * grave : l'argent est pris et la place a ete rendue. Ce n'est pas un
     * {@code MISMATCH} — le paiement est bon, c'est le service qui ne l'est
     * plus. D'ou {@code REFUND_REQUIRED}.</p>
     */
    private Outcome refuseTransition(PaymentAttemptEntity attempt, AggregatorPaymentStatus status,
            String correlationId) {
        if (attempt.getStatus() == PaymentAttemptStatus.EXPIRED
                && status.state() == AggregatorPaymentStatus.State.SUCCESS) {
            attempt.recordProviderAmounts(status.fee(), status.netAmount());
            attempt.markRefundRequired("Paiement confirme apres l'abandon : service non garanti");
            attempts.save(attempt);
            log.error("event=PAYMENT_SUCCESS_AFTER_EXPIRY reference={} sourceType={} sourceId={} "
                    + "amount={} {} correlationId={} action=MANUAL_REFUND_REQUIRED",
                    attempt.getReference(), attempt.getSourceService(), attempt.getSourceId(),
                    attempt.getAmount(), attempt.getCurrency(), correlationId);
            return Outcome.REFUND_REQUIRED;
        }

        log.warn("event=PAYMENT_TRANSITION_REFUSED reference={} from={} to={} correlationId={}",
                attempt.getReference(), attempt.getStatus(), status.state(), correlationId);
        return Outcome.REFUSED;
    }
}

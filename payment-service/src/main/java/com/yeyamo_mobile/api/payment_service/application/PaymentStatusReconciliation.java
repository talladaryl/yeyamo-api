package com.yeyamo_mobile.api.payment_service.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.yeyamo_mobile.api.payment_service.infrastructure.aggregator.HrSkillsPayClient;
import com.yeyamo_mobile.api.payment_service.infrastructure.persistence.PaymentAttemptEntity;
import com.yeyamo_mobile.api.payment_service.infrastructure.persistence.PaymentAttemptRepository;

/**
 * Relit chaque minute le statut des paiements en attente.
 *
 * <p><strong>Pourquoi un ordonnanceur dedie.</strong>
 * {@code AdminPaymentService.processQueued} tournait toutes les trente
 * secondes sur la file {@code payment_reconciliation_jobs}, mais se contentait
 * de clore les travaux en comptant les anomalies <em>locales</em> : il
 * n'interrogeait jamais l'agregateur. Cette file reste utile — c'est la trace
 * des campagnes de reconciliation demandees par un administrateur, avec leur
 * intervalle — alors qu'ici il s'agit d'une surveillance continue, sans
 * demande et sans trace a produire. Les deux ne se recouvrent pas, et melanger
 * les deux rythmes dans la meme methode aurait rendu chacun illisible.</p>
 *
 * <p><strong>Pourquoi elle est indispensable.</strong> Le webhook est le seul
 * autre chemin par lequel un paiement se conclut. Il peut ne jamais arriver :
 * adresse injoignable, panne reseau, deploiement en cours. Sans cette
 * relecture, le paiement resterait {@code INITIATED} pour toujours et la place
 * ne reviendrait jamais au stock.</p>
 */
// R2 lot B : les paiements sont fermes en V1, donc ce balayage n'a rien a reconcilier.
// Le bean n'est pas cree du tout -- la tache planifiee ne se declenche jamais, plutot que
// de tourner chaque minute pour lire une table vide. Sur un VPS qui porte 29 conteneurs,
// une tache inutile de moins compte.
//
// Pas de `matchIfMissing` : une propriete absente laisse donc le balayage ETEINT, ce qui
// est coherent avec le defaut `false` de `yeyamo.payments.enabled`.
@ConditionalOnProperty(name = "yeyamo.payments.enabled", havingValue = "true")
@Service
public class PaymentStatusReconciliation {

    private static final Logger log = LoggerFactory.getLogger(PaymentStatusReconciliation.class);

    /**
     * On laisse deux minutes avant de s'inquieter.
     *
     * <p>Un paiement Mobile Money se confirme en quelques dizaines de secondes.
     * Interroger plus tot ne ferait que consommer la limite de debit de
     * l'agregateur pendant que le webhook arrive de lui-meme.</p>
     */
    static final Duration GRACE = Duration.ofMinutes(2);

    /** Par lots, pour qu'un retard accumule ne produise pas une rafale. */
    static final int BATCH_SIZE = 50;

    private final PaymentAttemptRepository attempts;
    private final HrSkillsPayClient client;
    private final AggregatorStatusApplier applier;

    public PaymentStatusReconciliation(PaymentAttemptRepository attempts, HrSkillsPayClient client,
            AggregatorStatusApplier applier) {
        this.attempts = Objects.requireNonNull(attempts, "PaymentAttemptRepository est requis");
        this.client = Objects.requireNonNull(client, "HrSkillsPayClient est requis");
        this.applier = Objects.requireNonNull(applier, "AggregatorStatusApplier est requis");
    }

    /**
     * Chaque minute : les paiements en attente depuis plus de deux minutes.
     *
     * <p>Chaque paiement est traite dans sa propre transaction, portee par
     * {@link AggregatorStatusApplier#apply} : une ligne en defaut ne doit pas
     * annuler le travail fait sur les autres. La lecture de statut ne leve
     * jamais — elle rend {@code UNKNOWN} — donc seule une ecriture peut
     * echouer ici.</p>
     */
    @Scheduled(cron = "${payment.reconciliation.status-cron:0 * * * * *}")
    public void reconcilePendingPayments() {
        Instant threshold = Instant.now().minus(GRACE);
        List<PaymentAttemptEntity> pending = attempts.findPendingOlderThan(threshold, BATCH_SIZE);
        if (pending.isEmpty()) return;

        log.info("event=PAYMENT_RECONCILIATION_SWEEP candidates={}", pending.size());
        int changed = 0;
        for (PaymentAttemptEntity attempt : pending) {
            try {
                AggregatorStatusApplier.Outcome outcome =
                        applier.apply(attempt, client.readStatus(attempt.getReference()), null);
                if (outcome != AggregatorStatusApplier.Outcome.UNCHANGED) changed++;
            } catch (RuntimeException failure) {
                // La reference seule : jamais le detail, qui pourrait porter le
                // corps d'une reponse.
                log.error("event=PAYMENT_RECONCILIATION_FAILED reference={} reason={}",
                        attempt.getReference(), failure.getClass().getSimpleName());
            }
        }
        log.info("event=PAYMENT_RECONCILIATION_DONE candidates={} changed={}", pending.size(), changed);
    }
}

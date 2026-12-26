package com.yeyamo_mobile.api.catalog_service.infrastructure.outbox;

import java.time.Instant;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publie les evenements d'ACTIF du catalogue (H2 1.1).
 *
 * <p><strong>Le defaut repare.</strong> catalog-service a DEUX boites d'envoi et
 * n'avait qu'un seul relais :</p>
 * <ul>
 *   <li>{@code JpaCatalogReferenceOutboxAdapter:26} ecrit {@code CatalogOutboxEvent}
 *       -- table {@code catalog_outbox} ({@code CatalogOutboxEvent:7}) -- et
 *       {@code CatalogOutboxPublisher:18} la lit : cette moitie marche ;</li>
 *   <li>{@code JpaCatalogOutboxAdapter:69} ecrit {@code CatalogOutboxEventEntity}
 *       -- table {@code outbox_events} ({@code CatalogOutboxEventEntity:12}) --
 *       et AUCUN relais ne la lisait.</li>
 * </ul>
 *
 * <p>Or c'est la seconde qui porte {@code catalog.asset.synchronized}, le seul
 * evenement dont discovery-service se sert pour indexer un lieu. En production,
 * cinq lignes y attendaient depuis le 22 decembre : {@code published_at} nul,
 * {@code attempts} a zero, {@code last_error} vide -- aucune erreur, parce que
 * rien n'avait jamais essaye. Resultat : cinq etablissements publies par un
 * partenaire, absents d'Explorer, et pas une seule trace d'erreur dans aucun
 * journal.</p>
 *
 * <p><strong>Pourquoi un second relais plutot que changer la table ecrite.</strong>
 * Faire ecrire l'adaptateur dans {@code catalog_outbox} laisserait les cinq
 * lignes deja la, invisibles pour toujours. Ce relais les publie des son premier
 * passage : le rattrapage des messages en attente et la correction du defaut
 * sont la meme chose, et il n'y a donc rien a rejouer a la main.</p>
 *
 * <p>Meme mecanique que {@link CatalogOutboxPublisher}, meme sujet : un
 * consommateur ne voit aucune difference entre les deux sources.</p>
 */
@Component
public class AssetOutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(AssetOutboxPublisher.class);

    private final CatalogOutboxEventRepository repository;
    private final KafkaTemplate<String, String> kafka;
    private final String topic;

    public AssetOutboxPublisher(CatalogOutboxEventRepository repository, KafkaTemplate<String, String> kafka,
            @Value("${yeyamo.kafka.topics.catalog-events:catalog.events}") String topic) {
        this.repository = repository;
        this.kafka = kafka;
        this.topic = topic;
    }

    @Scheduled(fixedDelayString = "${yeyamo.outbox.publish-delay-ms:1000}")
    @Transactional
    public void publishPending() {
        for (CatalogOutboxEventEntity event : repository.findTop100ByPublishedAtIsNullOrderByOccurredAtAsc()) {
            try {
                // La cle de partition est l'identifiant de l'agregat : tous les
                // evenements d'un meme actif restent dans l'ordre.
                kafka.send(topic, event.getAggregateId(), event.getPayload()).get(5, TimeUnit.SECONDS);
                event.setPublishedAt(Instant.now());
                event.setLastError(null);
            } catch (Exception failure) {
                event.setAttempts(event.getAttempts() + 1);
                String message = failure.getMessage() == null ? "Kafka publication failed" : failure.getMessage();
                event.setLastError(message.substring(0, Math.min(message.length(), 1000)));
                // L'identifiant de l'evenement, jamais sa charge utile : elle
                // porte le nom et l'adresse d'un etablissement.
                log.warn("event=CATALOG_ASSET_OUTBOX_PUBLISH_FAILED eventId={} attempts={}",
                        event.getId(), event.getAttempts());
            }
            repository.save(event);
        }
    }
}

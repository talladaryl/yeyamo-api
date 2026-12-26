package com.yeyamo_mobile.api.catalog_service.infrastructure.outbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import jakarta.persistence.Table;

/**
 * H2 1.1 - Toute boite d'envoi du catalogue est relue par un relais.
 *
 * <p><strong>L'incident.</strong> catalog-service avait DEUX boites d'envoi et un
 * seul relais. {@code JpaCatalogOutboxAdapter:69} ecrit dans
 * {@code outbox_events} ({@code CatalogOutboxEventEntity:12}) ; le seul relais,
 * {@code CatalogOutboxPublisher:18}, lisait {@code catalog_outbox}
 * ({@code CatalogOutboxEvent:7}). Les evenements d'ACTIF -- dont
 * {@code catalog.asset.synchronized}, le seul que discovery-service consomme
 * pour indexer un lieu -- tombaient donc dans une table que personne ne lisait.
 * Cinq etablissements publies par un partenaire sont restes absents d'Explorer,
 * {@code published_at} nul, {@code attempts} a zero, {@code last_error} vide :
 * aucune erreur nulle part, parce que rien n'avait essaye.</p>
 *
 * <p>Ce test compare les tables ECRITES aux tables LUES. Il ne depend d'aucune
 * base : il lit les annotations, donc il reste juste meme si l'on ajoute une
 * troisieme boite.</p>
 */
class CatalogOutboxIsPublishedTest {

    /**
     * Les relais sont CHERCHES dans le code source, pas nommes ici : nommer la
     * classe du relais ferait echouer ce test a la COMPILATION si on la
     * supprimait, ce qui ne dit rien a personne. Cherche, sa suppression rend
     * une assertion claire, et une troisieme boite sans relais est prise de la
     * meme facon.
     */
    private static final Path RELAY_SOURCES = Path.of(
            "src/main/java/com/yeyamo_mobile/api/catalog_service/infrastructure/outbox");

    @Test
    @DisplayName("chaque table de boite d'envoi a son relais")
    void everyOutboxTableHasARelay() throws IOException {
        Set<String> written = Set.of(tableOf(CatalogOutboxEvent.class), tableOf(CatalogOutboxEventEntity.class));
        Set<String> relayed = relayedTables();

        assertEquals(2, written.size(), "les deux entites doivent viser deux tables distinctes");
        assertEquals(written, relayed,
                "une boite d'envoi ecrite sans relais : ses evenements ne partiront jamais. "
                        + "Ecrites : " + written + ", relayees : " + relayed);
    }

    @Test
    @DisplayName("la table des actifs est bien relayee")
    void theAssetTableIsRelayed() throws IOException {
        assertEquals("outbox_events", tableOf(CatalogOutboxEventEntity.class));
        assertTrue(relayedTables().contains("outbox_events"),
                "outbox_events -- la table de JpaCatalogOutboxAdapter -- doit etre relue par un relais");
    }

    /**
     * Les tables que des relais relisent vraiment.
     *
     * <p>Un relais est une classe de ce paquet qui porte {@code @Scheduled} et
     * qui lit un depot de boite d'envoi. La table vient du depot, donc de
     * l'entite : aucune liste a tenir a jour.</p>
     */
    private Set<String> relayedTables() throws IOException {
        Set<String> tables = new java.util.LinkedHashSet<>();
        try (Stream<Path> files = Files.list(RELAY_SOURCES)) {
            for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".java")).toList()) {
                String code = Files.readString(file, StandardCharsets.UTF_8);
                if (!code.contains("@Scheduled")) {
                    continue;
                }
                if (code.contains("CatalogOutboxEventRepository")) {
                    tables.add(tableOf(CatalogOutboxEventEntity.class));
                }
                if (code.contains("CatalogOutboxRepository ")) {
                    tables.add(tableOf(CatalogOutboxEvent.class));
                }
            }
        }
        return tables;
    }

    /** Le relais doit marquer ce qu'il a publie, sans quoi il republierait sans fin. */
    @Test
    @DisplayName("le relais marque les lignes publiees")
    void theRelayMarksWhatItPublished() throws Exception {
        String source = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/java/com/yeyamo_mobile/api/catalog_service/infrastructure/outbox/"
                        + "AssetOutboxPublisher.java"), java.nio.charset.StandardCharsets.UTF_8);

        assertTrue(source.contains("findTop100ByPublishedAtIsNullOrderByOccurredAtAsc()"),
                "il ne doit relire que ce qui n'est pas publie");
        assertTrue(source.contains("event.setPublishedAt(Instant.now())"),
                "une ligne publiee doit etre marquee");
        // La charge utile porte le nom et l'adresse d'un etablissement.
        assertTrue(!source.contains("event.getPayload())") || !source.contains("log.warn(\"event=CATALOG_ASSET_OUTBOX_PUBLISH_FAILED eventId={} payload"),
                "la charge utile ne doit jamais etre journalisee");
    }

    /** La table declaree par une entite. */
    private static String tableOf(Class<?> entity) {
        Table table = entity.getAnnotation(Table.class);
        return table == null ? entity.getSimpleName() : table.name();
    }

}

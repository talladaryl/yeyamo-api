package com.yeyamo_mobile.api.event_service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Garde de portabilité des migrations d'event-service.
 *
 * <p><strong>Pourquoi ce test et pas un rejeu Flyway sur H2.</strong> Le prompt
 * demandait un {@code FlywaySchemaValidationTest} sur le modèle de celui de
 * ticket-service. Je l'ai écrit, et il échoue — non à cause de mes migrations, mais de
 * l'historique :</p>
 * <ul>
 *   <li>six migrations déjà appliquées emploient {@code TIMESTAMPTZ} (V1, V4, V5, V8,
 *       V9, V10), un alias que H2 ne connaît pas, même en {@code MODE=PostgreSQL} ;</li>
 *   <li>{@code V1} crée un <strong>index partiel</strong>
 *       ({@code CREATE INDEX … WHERE published_at IS NULL}), que H2 ne sait pas faire
 *       et pour lequel il n'existe aucun contournement ;</li>
 *   <li>{@code V4} emploie des types propres à PostgreSQL.</li>
 * </ul>
 *
 * <p>Réécrire ces fichiers changerait leur somme de contrôle Flyway et
 * <strong>empêcherait le démarrage de toute base déjà migrée</strong>. Le test de
 * ticket-service ne passe que parce que ses migrations évitent par chance ces deux
 * constructions.</p>
 *
 * <p>Ce test garde donc ce qui peut l'être utilement : <strong>les migrations
 * ajoutées à partir de V11 restent portables</strong>, pour que la règle « compatible
 * H2 » cesse de dépendre de la vigilance de chacun. Les anciennes sont listées
 * nommément, pour que leur état soit un fait consigné et non une surprise.</p>
 */
class MigrationPortabilityTest {

    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration");

    /** Les versions antérieures, dont l'historique est figé. */
    private static final Map<String, String> KNOWN_POSTGRES_ONLY = Map.of(
            "V1__create_event_schema.sql", "TIMESTAMPTZ et index partiel",
            "V4__add_multi_country_event_geography.sql", "TIMESTAMPTZ et types PostgreSQL",
            "V5__add_event_place_read_model.sql", "TIMESTAMPTZ",
            "V8__add_public_outing_fields.sql", "TIMESTAMPTZ",
            "V9__add_event_social_distribution.sql", "TIMESTAMPTZ",
            "V10__add_event_create_idempotency.sql", "TIMESTAMPTZ");

    /** Première version soumise à la garde. */
    private static final int FIRST_GUARDED_VERSION = 11;

    private static final Pattern PARTIAL_INDEX =
            Pattern.compile("create\\s+(unique\\s+)?index[^;]*\\bwhere\\b", Pattern.CASE_INSENSITIVE);

    @Test
    @DisplayName("Les migrations ajoutées à partir de V11 n'emploient rien que H2 ignore")
    void recentMigrationsStayPortable() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (Path file : files()) {
            String name = file.getFileName().toString();
            if (version(name) < FIRST_GUARDED_VERSION) {
                continue;
            }
            String sql = Files.readString(file, StandardCharsets.UTF_8);
            String lower = sql.toLowerCase(Locale.ROOT);
            if (lower.contains("timestamptz")) {
                offenders.add(name + " : TIMESTAMPTZ, ecrire TIMESTAMP WITH TIME ZONE");
            }
            if (PARTIAL_INDEX.matcher(sql).find()) {
                offenders.add(name + " : index partiel, non supporte par H2");
            }
            if (lower.contains("gen_random_uuid")) {
                offenders.add(name + " : gen_random_uuid(), generer l'identifiant dans le code");
            }
            if (lower.contains("jsonb")) {
                offenders.add(name + " : JSONB, ecrire TEXT ou JSON");
            }
        }
        assertThat(offenders).isEmpty();
    }

    @Test
    @DisplayName("L'état des anciennes migrations est consigné, pas découvert")
    void olderMigrationsAreDocumented() throws IOException {
        for (Map.Entry<String, String> known : KNOWN_POSTGRES_ONLY.entrySet()) {
            Path file = MIGRATIONS.resolve(known.getKey());
            assertThat(Files.exists(file))
                    .as("la migration %s a disparu : mettez cette liste a jour", known.getKey())
                    .isTrue();
        }
        // Si quelqu'un rend l'une d'elles portable, ce test le signale pour que la
        // liste — et le commentaire de classe — soient corrigés.
        List<String> nowPortable = new ArrayList<>();
        for (String name : KNOWN_POSTGRES_ONLY.keySet()) {
            String sql = Files.readString(MIGRATIONS.resolve(name), StandardCharsets.UTF_8)
                    .toLowerCase(Locale.ROOT);
            if (!sql.contains("timestamptz") && !PARTIAL_INDEX.matcher(sql).find()
                    && !sql.contains("jsonb") && !sql.contains("gen_random_uuid")) {
                nowPortable.add(name);
            }
        }
        assertThat(nowPortable)
                .as("ces migrations sont devenues portables : retirez-les de la liste")
                .isEmpty();
    }

    @Test
    @DisplayName("V13 est bien présente et porte les trois changements de P4b")
    void partnerEventMigrationIsComplete() throws IOException {
        String sql = Files.readString(MIGRATIONS.resolve("V13__partner_events.sql"), StandardCharsets.UTF_8)
                .toLowerCase(Locale.ROOT);

        assertThat(sql).contains("organizer_type");
        assertThat(sql).contains("alter column capacity drop not null");
        assertThat(sql).contains("create table if not exists event_media");
    }

    private static List<Path> files() throws IOException {
        try (var paths = Files.list(MIGRATIONS)) {
            return paths.filter(path -> path.getFileName().toString().endsWith(".sql")).sorted().toList();
        }
    }

    private static int version(String fileName) {
        String digits = fileName.substring(1, fileName.indexOf("__"));
        return Integer.parseInt(digits);
    }
}

package com.yeyamo_mobile.api.booking_service;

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
 * Garde de portabilité des migrations de booking-service.
 *
 * <p><strong>Pourquoi ce test et pas un rejeu Flyway sur H2.</strong> L'historique de
 * ce service n'est pas rejouable :</p>
 * <ul>
 *   <li>{@code V1__booking_schema.sql} emploie {@code TIMESTAMPTZ} partout, crée un
 *       <strong>index partiel</strong>
 *       ({@code CREATE INDEX … WHERE published_at IS NULL}) et installe un
 *       <strong>trigger plpgsql</strong> qui rend {@code booking_history} immuable ;</li>
 *   <li>{@code V4} emploie {@code TIMESTAMPTZ} et {@code gen_random_uuid()} ;</li>
 *   <li>{@code V5} emploie {@code TIMESTAMPTZ}.</li>
 * </ul>
 *
 * <p>Réécrire ces fichiers changerait leur somme de contrôle Flyway et
 * <strong>empêcherait le démarrage de toute base déjà migrée</strong>. Ce test garde
 * donc ce qui peut l'être utilement, comme celui d'event-service : <strong>les
 * migrations ajoutées à partir de V10 restent portables</strong>, et les anciennes sont
 * listées nommément pour que leur état soit un fait consigné.</p>
 */
class MigrationPortabilityTest {

    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration");

    /** Les versions antérieures, dont l'historique est figé. */
    private static final Map<String, String> KNOWN_POSTGRES_ONLY = Map.of(
            "V1__booking_schema.sql", "TIMESTAMPTZ, index partiel et trigger plpgsql",
            "V4__add_multi_country_bookings.sql", "TIMESTAMPTZ et gen_random_uuid()",
            "V5__add_place_support.sql", "TIMESTAMPTZ");

    /** Première version soumise à la garde : celle des offres réservables. */
    private static final int FIRST_GUARDED_VERSION = 10;

    private static final Pattern PARTIAL_INDEX =
            Pattern.compile("create\\s+(unique\\s+)?index[^;]*\\bwhere\\b", Pattern.CASE_INSENSITIVE);

    @Test
    @DisplayName("Les migrations ajoutées à partir de V10 n'emploient rien que H2 ignore")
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
            if (lower.contains("plpgsql")) {
                offenders.add(name + " : plpgsql, non supporte par H2");
            }
        }
        assertThat(offenders).isEmpty();
    }

    @Test
    @DisplayName("L'état des anciennes migrations est consigné, pas découvert")
    void olderMigrationsAreDocumented() throws IOException {
        for (String name : KNOWN_POSTGRES_ONLY.keySet()) {
            assertThat(Files.exists(MIGRATIONS.resolve(name)))
                    .as("la migration %s a disparu : mettez cette liste a jour", name)
                    .isTrue();
        }
        List<String> nowPortable = new ArrayList<>();
        for (String name : KNOWN_POSTGRES_ONLY.keySet()) {
            String sql = Files.readString(MIGRATIONS.resolve(name), StandardCharsets.UTF_8)
                    .toLowerCase(Locale.ROOT);
            if (!sql.contains("timestamptz") && !PARTIAL_INDEX.matcher(sql).find()
                    && !sql.contains("jsonb") && !sql.contains("gen_random_uuid")
                    && !sql.contains("plpgsql")) {
                nowPortable.add(name);
            }
        }
        assertThat(nowPortable)
                .as("ces migrations sont devenues portables : retirez-les de la liste")
                .isEmpty();
    }

    @Test
    @DisplayName("V10 porte les offres réservables et le rattachement des créneaux")
    void offerMigrationIsComplete() throws IOException {
        String sql = Files.readString(MIGRATIONS.resolve("V10__bookable_offers.sql"), StandardCharsets.UTF_8)
                .toLowerCase(Locale.ROOT);

        assertThat(sql).contains("create table if not exists bookable_offers");
        assertThat(sql).contains("create table if not exists bookable_offer_media");
        assertThat(sql).contains("alter table activity_slots add column if not exists offer_id");
        // Les bornes du modele sont aussi en base : elles ne dependent pas du seul code.
        assertThat(sql).contains("kind in ('activity', 'table')");
        assertThat(sql).contains("deposit_rate >= 10 and deposit_rate <= 50");
        assertThat(sql).contains("late_tolerance_minutes in (15, 30)");
        assertThat(sql).contains("max_party_size >= 1 and max_party_size <= 20");
    }

    private static List<Path> files() throws IOException {
        try (var paths = Files.list(MIGRATIONS)) {
            return paths.filter(path -> path.getFileName().toString().endsWith(".sql")).sorted().toList();
        }
    }

    private static int version(String fileName) {
        return Integer.parseInt(fileName.substring(1, fileName.indexOf("__")));
    }
}

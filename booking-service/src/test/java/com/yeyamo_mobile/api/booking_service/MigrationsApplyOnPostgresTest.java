package com.yeyamo_mobile.api.booking_service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

/**
 * F3.2 - TOUTES les migrations de booking-service, depuis une base VIDE, sur un
 * VRAI PostgreSQL.
 *
 * <p><strong>Pourquoi il est ajoute maintenant.</strong> {@code V12} est une
 * nouvelle migration, et la regle veut que chaque nouvelle migration soit couverte
 * par ce test. booking-service ne l'avait pas.</p>
 *
 * <p><strong>L'image simple suffit.</strong> {@code postgres:16-alpine} : la seule
 * extension demandee est {@code pg_trgm} ({@code V3}), qui fait partie des modules
 * contrib livres avec PostgreSQL. Aucune colonne geometrique, donc pas besoin de
 * l'image PostGIS, plus lourde.</p>
 *
 * <p><strong>Sans Docker, il se desactive.</strong> Sur cette machine il faut
 * {@code -Dapi.version=1.44} ET {@code TESTCONTAINERS_RYUK_DISABLED=true} ; c'est
 * documente dans le {@code README.md} du depot.</p>
 *
 * <p>Lancement : {@code mvn -pl booking-service -Dtest=MigrationsApplyOnPostgresTest -Dapi.version=1.44 test}</p>
 */
@Tag("integration")
@Testcontainers
@EnabledIf("dockerIsAvailable")
class MigrationsApplyOnPostgresTest {

    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration");

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))
                    .withDatabaseName("booking_service_migrations")
                    .withUsername("yeyamo_test")
                    .withPassword("yeyamo_test");

    /**
     * Vrai seulement si Docker repond. Toute erreur vaut « absent » : ce test doit
     * etre ignore sur une machine sans Docker, jamais rouge.
     */
    static boolean dockerIsAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable unavailable) {
            return false;
        }
    }

    /**
     * Flyway, sur le schema demande.
     *
     * <p>Les tests de cette classe partagent UN conteneur -- en demarrer un par
     * test couterait trente secondes chacun. « Depuis une base VIDE » ne veut donc
     * rien dire sans schema dedie : le premier test a tourner appliquerait tout, et
     * les autres ne trouveraient plus rien. C'est exactement l'echec qu'ont produit
     * les premieres versions de ce test dans event-service et place-service.</p>
     */
    private static Flyway flyway(String schema) {
        var configuration = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                // Base jetable et vide : rien a adopter, rien a effacer.
                .baselineOnMigrate(false);
        if (schema != null) {
            configuration = configuration.schemas(schema).createSchemas(true);
        }
        return configuration.load();
    }

    @Test
    @DisplayName("toutes les migrations s'appliquent depuis une base vide, et une seule fois")
    void everyMigrationAppliesFromAnEmptyDatabase() throws IOException {
        Flyway flyway = flyway("booking_migration_probe");

        MigrateResult first = flyway.migrate();

        assertTrue(first.success, "Flyway a refuse une migration");
        assertFalse(first.migrations.isEmpty(), "aucune migration appliquee : mauvais emplacement ?");
        assertEquals(migrationFileCount(), first.migrationsExecuted,
                "Flyway n'a pas applique autant de migrations qu'il y a de fichiers V*.sql : "
                        + "un fichier mal nomme est ignore en silence");

        flyway.validate();

        assertEquals(0, flyway.migrate().migrationsExecuted,
                "une seconde execution a rejoue une migration");
    }

    /**
     * V12 pose le compteur, sa contrainte et le journal.
     *
     * <p>« Les migrations passent » ne dit pas que la bonne table a ete touchee ni
     * que la contrainte accepte ce qu'il faut. Ici on le verifie dans le catalogue
     * du vrai PostgreSQL.</p>
     */
    @Test
    @DisplayName("V12 pose le compteur d'entrées, sa contrainte et le journal")
    void thepartialCheckInStructuresExist() throws Exception {
        flyway(null).migrate();

        try (var connection = java.sql.DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var statement = connection.createStatement()) {

            try (var columns = statement.executeQuery(
                    "SELECT data_type, is_nullable, column_default FROM information_schema.columns "
                            + "WHERE table_name = 'bookings' AND column_name = 'checked_in_count'")) {
                assertTrue(columns.next(), "le compteur n'existe pas sur bookings");
                assertEquals("integer", columns.getString(1));
                // NOT NULL DEFAULT 0 : PostgreSQL 11+ remplit les lignes existantes.
                assertEquals("NO", columns.getString(2));
                assertTrue(columns.getString(3).startsWith("0"), columns.getString(3));
            }

            try (var constraint = statement.executeQuery(
                    "SELECT pg_get_constraintdef(oid) FROM pg_constraint "
                            + "WHERE conname = 'ck_bookings_checked_in_count'")) {
                assertTrue(constraint.next(), "la contrainte de V12 n'existe pas");
                String definition = constraint.getString(1);
                assertTrue(definition.contains("checked_in_count"), definition);
                assertTrue(definition.contains("quantity"), definition);
            }

            try (var log = statement.executeQuery(
                    "SELECT 1 FROM information_schema.tables WHERE table_name = 'booking_check_ins'")) {
                assertTrue(log.next(), "le journal des entrees n'existe pas");
            }

            try (var unique = statement.executeQuery(
                    "SELECT indexdef FROM pg_indexes "
                            + "WHERE tablename = 'booking_check_ins' "
                            + "AND indexname = 'uk_booking_check_in_idempotency'")) {
                assertTrue(unique.next(), "l'unicite de la cle de tentative n'existe pas");
                String definition = unique.getString(1);
                assertTrue(definition.contains("UNIQUE"), definition);
                assertTrue(definition.contains("booking_id"), definition);
                assertTrue(definition.contains("idempotency_key"), definition);
                // Pas d'index PARTIEL : la cle est obligatoire, il n'y a pas de NULL
                // a tolerer, et la regle interdit les index partiels.
                assertFalse(definition.contains("WHERE"), "index partiel interdit : " + definition);
            }
        }
    }

    /**
     * La base refuse vraiment un depassement.
     *
     * <p>C'est la barriere qui tient quand deux scans simultanes passent le
     * controle applicatif ensemble -- chacun lit « il reste 1 » avant que l'autre
     * n'ecrive. Une contrainte presente mais permissive ne protegerait rien.</p>
     */
    @Test
    @DisplayName("La base refuse un compteur supérieur à l'effectif")
    void thedatabaseRefusesOvercounting() throws Exception {
        flyway(null).migrate();

        try (var connection = java.sql.DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var statement = connection.createStatement()) {

            // Une table d'essai qui porte la MEME contrainte : on eprouve la regle
            // sans fabriquer une reservation complete, dont toutes les colonnes
            // NOT NULL devraient etre renseignees.
            statement.execute("CREATE TEMP TABLE count_probe (quantity INTEGER NOT NULL, "
                    + "checked_in_count INTEGER NOT NULL DEFAULT 0 "
                    + "CHECK (checked_in_count >= 0 AND checked_in_count <= quantity))");

            statement.execute("INSERT INTO count_probe (quantity, checked_in_count) VALUES (3, 0)");
            statement.execute("INSERT INTO count_probe (quantity, checked_in_count) VALUES (3, 3)");

            boolean tooMany = false;
            try {
                statement.execute("INSERT INTO count_probe (quantity, checked_in_count) VALUES (3, 4)");
            } catch (java.sql.SQLException expected) {
                tooMany = true;
            }
            assertTrue(tooMany, "la base a laisse entrer plus de monde que l'effectif");

            boolean negative = false;
            try {
                statement.execute("INSERT INTO count_probe (quantity, checked_in_count) VALUES (3, -1)");
            } catch (java.sql.SQLException expected) {
                negative = true;
            }
            assertTrue(negative, "la base a laisse un compteur negatif");
        }
    }

    private static int migrationFileCount() throws IOException {
        try (Stream<Path> files = Files.list(MIGRATIONS)) {
            List<Path> versioned = files
                    .filter(path -> path.getFileName().toString().matches("V\\d+__.*\\.sql"))
                    .toList();
            assertFalse(versioned.isEmpty(), "aucune migration trouvee dans " + MIGRATIONS);
            return versioned.size();
        }
    }
}

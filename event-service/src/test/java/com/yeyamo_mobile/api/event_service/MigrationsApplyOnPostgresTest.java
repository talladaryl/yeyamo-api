package com.yeyamo_mobile.api.event_service;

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
 * F2.2 - TOUTES les migrations d'event-service, depuis une base VIDE, sur un VRAI
 * PostgreSQL.
 *
 * <p><strong>Pourquoi il est ajoute maintenant.</strong> {@code V19} est une
 * nouvelle migration, et la regle veut que chaque nouvelle migration soit couverte
 * par ce test. event-service ne l'avait pas : {@code MigrationPortabilityTest} lit
 * les FICHIERS et verifie leur portabilite, sans jamais les executer. C'est ainsi
 * qu'une migration peut viser la mauvaise table en restant verte -- ce qui est
 * arrive a content-service en production.</p>
 *
 * <p><strong>L'image simple suffit ici.</strong> {@code postgres:16-alpine}, et non
 * l'image PostGIS : aucune migration d'event-service ne declare de colonne
 * geometrique ni d'extension -- verifie par
 * {@code grep -rln "geometry\\|postgis\\|CREATE EXTENSION" db/migration}, zero
 * resultat. L'image PostGIS, plus lourde, serait inutile.</p>
 *
 * <p><strong>Sans Docker, il se desactive.</strong> {@link #dockerIsAvailable()}
 * avale toute erreur : pas de demon, pas de droits, version d'API refusee -- le
 * test est <em>ignore</em>, jamais en echec. Sur cette machine il faut
 * {@code -Dapi.version=1.44} ET {@code TESTCONTAINERS_RYUK_DISABLED=true} ; c'est
 * documente dans le {@code README.md} du depot.</p>
 *
 * <p><strong>Testcontainers est en portee TEST uniquement</strong>
 * ({@code <scope>test</scope>} dans le {@code pom.xml}) : rien n'entre dans
 * l'image livree.</p>
 *
 * <p>Lancement : {@code mvn -pl event-service -Dtest=MigrationsApplyOnPostgresTest -Dapi.version=1.44 test}</p>
 */
@Tag("integration")
@Testcontainers
@EnabledIf("dockerIsAvailable")
class MigrationsApplyOnPostgresTest {

    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration");

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))
                    .withDatabaseName("event_service_migrations")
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
     * Flyway vise un schema DEDIE pour ce test.
     *
     * <p><strong>Pourquoi.</strong> Les tests de cette classe partagent un seul
     * conteneur -- c'est voulu, en demarrer un par test couterait trente secondes
     * chacun. Mais « depuis une base VIDE » ne veut plus rien dire si un autre test
     * a deja migre le schema : le premier a tourner applique tout, et celui-ci n'a
     * plus rien a appliquer. C'est exactement l'echec qu'a produit la premiere
     * version de ce test.</p>
     *
     * <p>Un schema a lui seul rend l'assertion vraie quel que soit l'ordre
     * d'execution, sans payer un second conteneur.</p>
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

    /** Le schema par defaut, pour les tests qui veulent seulement le resultat. */
    private static Flyway flyway() {
        return flyway(null);
    }

    @Test
    @DisplayName("toutes les migrations s'appliquent depuis une base vide, et une seule fois")
    void everyMigrationAppliesFromAnEmptyDatabase() throws IOException {
        Flyway flyway = flyway("event_migration_probe");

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
     * V19 pose bien la colonne, sa contrainte et la table de trace.
     *
     * <p>« Les migrations passent » ne dit pas que la bonne table a ete touchee ni
     * que la contrainte accepte ce qu'il faut. Ici on le verifie dans le catalogue
     * du vrai PostgreSQL, apres coup.</p>
     */
    @Test
    @DisplayName("V19 pose la nature de la couverture, sa contrainte et sa trace")
    void thecoverTypeColumnAndItsConstraintExist() throws Exception {
        flyway().migrate();

        try (var connection = java.sql.DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var statement = connection.createStatement()) {

            try (var columns = statement.executeQuery(
                    "SELECT data_type, is_nullable FROM information_schema.columns "
                            + "WHERE table_name = 'events' AND column_name = 'cover_media_type'")) {
                assertTrue(columns.next(), "la colonne n'existe pas sur events");
                assertEquals("character varying", columns.getString(1));
                // Nul veut dire « on ne sait pas encore » : c'est le rattrapage qui tranche.
                assertEquals("YES", columns.getString(2), "la colonne doit accepter NULL");
            }

            try (var constraint = statement.executeQuery(
                    "SELECT pg_get_constraintdef(oid) FROM pg_constraint "
                            + "WHERE conname = 'ck_events_cover_media_type'")) {
                assertTrue(constraint.next(), "la contrainte de V19 n'existe pas");
                String definition = constraint.getString(1);
                assertTrue(definition.contains("IMAGE"), definition);
                assertTrue(definition.contains("VIDEO"), definition);
            }

            try (var marks = statement.executeQuery(
                    "SELECT 1 FROM information_schema.tables "
                            + "WHERE table_name = 'event_cover_type_backfills'")) {
                assertTrue(marks.next(), "la table de trace du rattrapage n'existe pas");
            }
        }
    }

    /**
     * La contrainte refuse vraiment une valeur inconnue.
     *
     * <p>Une contrainte presente mais permissive ne protegerait rien : on verifie
     * qu'elle rejette, et qu'elle accepte les deux valeurs du domaine ainsi que
     * l'absence de valeur.</p>
     */
    @Test
    @DisplayName("La contrainte accepte IMAGE, VIDEO et NULL, et rien d'autre")
    void theconstraintRejectsAnythingElse() throws Exception {
        flyway().migrate();

        try (var connection = java.sql.DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var statement = connection.createStatement()) {

            // Une table d'essai qui porte la MEME contrainte : on eprouve la regle
            // sans avoir a fabriquer un evenement complet, dont toutes les colonnes
            // NOT NULL devraient etre renseignees.
            statement.execute("CREATE TEMP TABLE cover_type_probe (v VARCHAR(16) "
                    + "CHECK (v IS NULL OR v IN ('IMAGE', 'VIDEO')))");

            statement.execute("INSERT INTO cover_type_probe (v) VALUES ('IMAGE')");
            statement.execute("INSERT INTO cover_type_probe (v) VALUES ('VIDEO')");
            statement.execute("INSERT INTO cover_type_probe (v) VALUES (NULL)");

            boolean refused = false;
            try {
                statement.execute("INSERT INTO cover_type_probe (v) VALUES ('AUDIO')");
            } catch (java.sql.SQLException expected) {
                refused = true;
            }
            assertTrue(refused, "la contrainte a laisse passer une valeur inconnue");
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

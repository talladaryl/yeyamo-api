package com.yeyamo_mobile.api.place_service;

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
 * F0.2 - TOUTES les migrations de place-service, depuis une base VIDE, sur un
 * VRAI PostgreSQL.
 *
 * <p><strong>Pourquoi il est ajoute maintenant.</strong> {@code V14} est une
 * nouvelle migration, et la regle veut que chaque nouvelle migration soit
 * couverte par ce test. place-service ne l'avait pas : son seul test de schema,
 * {@code migration/CameroonGeographySeedTest}, lit les FICHIERS sans jamais les
 * executer. Une erreur de nom de table, comme celle qui a casse content-service
 * en production, serait passee inapercue ici aussi.</p>
 *
 * <p><strong>L'image est celle de la production.</strong> {@code postgis/postgis:16-3.4},
 * la meme que {@code docker-compose.yml:49} et que {@code deploy/postgres-init.Dockerfile:1}.
 * Ce n'est pas un detail de confort : {@code V1__create_legacy_place_schema.sql:1}
 * fait {@code CREATE EXTENSION IF NOT EXISTS postgis} et declare
 * {@code geometry(Point,4326)}. Sur {@code postgres:16-alpine}, utilise par les
 * autres tests du meme genre, {@code V1} echouerait des la premiere ligne.</p>
 *
 * <p><strong>Sans Docker, il se desactive.</strong> {@link #dockerIsAvailable()}
 * avale toute erreur : pas de demon, pas de droits, version d'API refusee -- le
 * test est <em>ignore</em>, jamais en echec. Sur une machine ou Docker Engine 29
 * refuse l'API negociee par defaut, il faut {@code -Dapi.version=1.44} ; c'est
 * documente dans le {@code README.md} du depot.</p>
 *
 * <p><strong>Testcontainers est en portee TEST uniquement</strong>
 * ({@code <scope>test</scope>} dans le {@code pom.xml}), comme Daryl l'a autorise
 * le 27/12 pour content-service, feed-service et recommendation-service : rien
 * n'entre dans l'image livree.</p>
 *
 * <p>Lancement : {@code mvn -pl place-service -Dtest=MigrationsApplyOnPostgresTest -Dapi.version=1.44 test}</p>
 */
@Tag("integration")
@Testcontainers
@EnabledIf("dockerIsAvailable")
class MigrationsApplyOnPostgresTest {

    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration");

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("postgis/postgis:16-3.4")
                    .asCompatibleSubstituteFor("postgres"))
                    .withDatabaseName("place_service_migrations")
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

    @Test
    @DisplayName("toutes les migrations s'appliquent depuis une base vide, et une seule fois")
    void everyMigrationAppliesFromAnEmptyDatabase() throws IOException {
        /*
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
        Flyway flyway = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .baselineOnMigrate(false)
                .schemas("place_migration_probe")
                .createSchemas(true)
                .load();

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
     * La colonne et l'index de tentative de V14 existent vraiment.
     *
     * <p>« Les migrations passent » ne dit pas que la bonne table a ete touchee.
     * Ici on le verifie dans le catalogue du vrai PostgreSQL, apres coup.</p>
     */
    @Test
    @DisplayName("V14 pose bien la colonne et l'index d'unicite sur places")
    void theIdempotencyColumnAndIndexExist() throws Exception {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .baselineOnMigrate(false)
                .load()
                .migrate();

        try (var connection = java.sql.DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var statement = connection.createStatement()) {

            try (var columns = statement.executeQuery(
                    "SELECT data_type FROM information_schema.columns "
                            + "WHERE table_name = 'places' AND column_name = 'idempotency_key'")) {
                assertTrue(columns.next(), "la colonne de tentative n'existe pas sur places");
                assertEquals("character varying", columns.getString(1));
            }

            try (var indexes = statement.executeQuery(
                    "SELECT indexdef FROM pg_indexes "
                            + "WHERE tablename = 'places' AND indexname = 'uk_place_partner_idempotency'")) {
                assertTrue(indexes.next(), "l'index d'unicite de V14 n'existe pas");
                String definition = indexes.getString(1);
                assertTrue(definition.contains("UNIQUE"), "l'index n'est pas unique : " + definition);
                assertTrue(definition.contains("partner_id"), definition);
                assertTrue(definition.contains("idempotency_key"), definition);
                // Pas d'index PARTIEL : la regle l'interdit, et PostgreSQL traite
                // deja les NULL comme distincts, donc beaucoup de lieux sans cle
                // cohabitent sans conflit.
                assertFalse(definition.contains("WHERE"), "index partiel interdit : " + definition);
            }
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

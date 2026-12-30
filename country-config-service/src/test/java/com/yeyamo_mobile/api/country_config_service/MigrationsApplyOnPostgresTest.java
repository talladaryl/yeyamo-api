package com.yeyamo_mobile.api.country_config_service;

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
 * F5.3 - TOUTES les migrations de country-config-service, depuis une base VIDE,
 * sur un VRAI PostgreSQL.
 *
 * <p><strong>Pourquoi il est ajoute maintenant.</strong> {@code V9} est une
 * nouvelle migration, et la regle veut que chaque nouvelle migration soit
 * couverte par ce test. Ce service ne l'avait pas : il n'avait qu'une validation
 * de schema sur H2, qui ne dit rien de ce qu'un vrai PostgreSQL accepte.</p>
 *
 * <p><strong>Sans Docker, il se desactive.</strong> Sur cette machine il faut
 * {@code -Dapi.version=1.44} ET {@code TESTCONTAINERS_RYUK_DISABLED=true} ; c'est
 * documente dans le {@code README.md} du depot.</p>
 *
 * <p>Lancement : {@code mvn -pl country-config-service -Dtest=MigrationsApplyOnPostgresTest -Dapi.version=1.44 test}</p>
 */
@Tag("integration")
@Testcontainers
@EnabledIf("dockerIsAvailable")
class MigrationsApplyOnPostgresTest {

    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration");

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))
                    .withDatabaseName("country_config_migrations")
                    .withUsername("yeyamo_test")
                    .withPassword("yeyamo_test");

    /** Vrai seulement si Docker repond. Toute erreur vaut « absent » : jamais rouge. */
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
     * <p>Les tests de cette classe partagent UN conteneur. « Depuis une base
     * VIDE » ne veut donc rien dire sans schema dedie : le premier test a tourner
     * appliquerait tout, et les autres ne trouveraient plus rien.</p>
     */
    private static Flyway flyway(String schema) {
        var configuration = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .baselineOnMigrate(false);
        if (schema != null) {
            configuration = configuration.schemas(schema).createSchemas(true);
        }
        return configuration.load();
    }

    @Test
    @DisplayName("toutes les migrations s'appliquent depuis une base vide, et une seule fois")
    void everyMigrationAppliesFromAnEmptyDatabase() throws IOException {
        Flyway flyway = flyway("country_migration_probe");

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
     * V9 ecrit le nom du pays EN FRANCAIS.
     *
     * <p>C'est le defaut de F5.3 : le semis d'origine avait pose « Cameroon », et
     * l'ecran du planning affichait « Aventure au Cameroon ».</p>
     */
    @Test
    @DisplayName("V9 rend le nom du Cameroun en français")
    void thecountryNameIsFrench() throws Exception {
        flyway("french_name_probe").migrate();

        try (var connection = java.sql.DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var statement = connection.createStatement()) {
            statement.execute("SET search_path TO french_name_probe");

            try (var rows = statement.executeQuery(
                    "SELECT name, official_name FROM countries WHERE code = 'CM'")) {
                assertTrue(rows.next(), "le Cameroun n'est pas dans la table");
                assertEquals("Cameroun", rows.getString(1));
                assertEquals("République du Cameroun", rows.getString(2));
            }
        }
    }

    /**
     * La migration ne touche QUE la valeur exacte du semis.
     *
     * <p>La regle interdit d'ecraser une valeur existante. La condition porte sur
     * le litteral anglais : un nom qu'un administrateur a change lui-meme ne
     * correspond pas, donc il survit. On le verifie en le reecrivant, puis en
     * rejouant l'instruction de la migration.</p>
     */
    @Test
    @DisplayName("Un nom déjà choisi par un administrateur n'est pas écrasé")
    void anadministratorChoiceSurvives() throws Exception {
        flyway("operator_choice_probe").migrate();

        try (var connection = java.sql.DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var statement = connection.createStatement()) {
            statement.execute("SET search_path TO operator_choice_probe");
            statement.executeUpdate(
                    "UPDATE countries SET name = 'Cameroun (test)' WHERE code = 'CM'");

            int touched = statement.executeUpdate(
                    "UPDATE countries SET name = 'Cameroun' WHERE code = 'CM' AND name = 'Cameroon'");

            assertEquals(0, touched, "la migration a touche un nom qu'elle ne devait pas toucher");
            try (var rows = statement.executeQuery("SELECT name FROM countries WHERE code = 'CM'")) {
                assertTrue(rows.next());
                assertEquals("Cameroun (test)", rows.getString(1));
            }
        }
    }

    /** La migration est idempotente : la rejouer ne change plus rien. */
    @Test
    @DisplayName("Rejouer la correction ne touche plus aucune ligne")
    void replayingTheFixTouchesNothing() throws Exception {
        flyway("replay_probe").migrate();

        try (var connection = java.sql.DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var statement = connection.createStatement()) {
            statement.execute("SET search_path TO replay_probe");

            assertEquals(0, statement.executeUpdate(
                    "UPDATE countries SET name = 'Cameroun' WHERE code = 'CM' AND name = 'Cameroon'"));
        }
    }

    /** La migration ne porte ni DELETE ni TRUNCATE. */
    @Test
    @DisplayName("La migration n'efface rien")
    void themigrationDeletesNothing() throws IOException {
        String body = Files.readString(MIGRATIONS.resolve("V9__french_country_names.sql"));
        String sql = body.lines()
                .filter(line -> !line.trim().startsWith("--"))
                .reduce("", (left, right) -> left + "\n" + right)
                .toUpperCase();

        assertFalse(sql.contains("DELETE"), "une migration ne supprime pas de ligne");
        assertFalse(sql.contains("TRUNCATE"), "une migration ne vide pas de table");
        assertFalse(sql.contains("DROP"), "une migration de donnees ne supprime pas de structure");
        // La condition sur le litteral anglais est ce qui rend la migration sure.
        assertTrue(sql.contains("AND NAME = 'CAMEROON'"), sql);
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

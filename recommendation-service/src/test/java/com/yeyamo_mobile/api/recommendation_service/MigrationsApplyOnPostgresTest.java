package com.yeyamo_mobile.api.recommendation_service;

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
 * AP 3.0 - TOUTES les migrations de recommendation-service, depuis une base VIDE, sur un
 * VRAI PostgreSQL.
 *
 * <p><strong>Pourquoi il existe.</strong> Le profil de test du module pose
 * {@code spring.flyway.enabled=false} et laisse Hibernate fabriquer le schema :
 * aucun test n'executait les migrations. C'est ainsi que
 * {@code V18__post_reference_state.sql} a pu viser {@code posts} au lieu de
 * {@code content_posts} et casser content-service en production pendant des
 * heures, tous les tests au vert. Et les executer sur H2 est impossible :
 * {@code V1} emploie {@code TIMESTAMPTZ}, que H2 refuse, et {@code V1} est deja
 * appliquee en production, donc immuable.</p>
 *
 * <p><strong>Pourquoi Testcontainers.</strong> C'etait jusqu'ici une dependance
 * interdite, et ce test s'activait sur une variable d'environnement pointant une
 * base d'essai. Daryl l'a autorisee le 27/12, en <strong>portee test
 * uniquement</strong> ({@code &lt;scope&gt;test&lt;/scope&gt;} dans le
 * {@code pom.xml}) : rien n'entre dans l'image livree.</p>
 *
 * <p><strong>Sans Docker, il se desactive.</strong> {@link #dockerIsAvailable()}
 * interroge Testcontainers et avale toute erreur : pas de demon, pas de droits,
 * version d'API refusee -- le test est <em>ignore</em>, jamais en echec. Sur une
 * machine ou Docker Engine 29 refuse l'API negociee par defaut, il faut
 * {@code -Dapi.version=1.44} ; c'est documente dans le {@code README.md} du
 * depot. {@code MigrationTablesExistTest}, lui, garde la porte a chaque build,
 * partout, sans Docker.</p>
 *
 * <p><strong>Ce qu'il verifie, au-dela de « ca passe ».</strong></p>
 * <ol>
 *   <li>Flyway applique tout sans erreur depuis une base vide ;</li>
 *   <li>le nombre de migrations appliquees est EXACTEMENT le nombre de fichiers
 *       {@code V*.sql} du module -- une migration oubliee dans l'image, ou un
 *       fichier mal nomme que Flyway ignore en silence, se voit ici ;</li>
 *   <li>{@code validate()} passe apres coup, donc les sommes de controle sont
 *       coherentes ;</li>
 *   <li>une seconde execution n'applique RIEN, donc aucune migration ne se
 *       rejoue.</li>
 * </ol>
 *
 * <p>Le conteneur est jetable et n'a aucun rapport avec la production : il n'y a
 * donc pas de garde-fou sur le nom de la base, contrairement a la version
 * precedente de ce test, qui exigeait « test » dans l'URL fournie.</p>
 *
 * <p>Lancement : {@code mvn -pl recommendation-service -Dtest=MigrationsApplyOnPostgresTest -Dapi.version=1.44 test}</p>
 */
@Tag("integration")
@Testcontainers
@EnabledIf("dockerIsAvailable")
class MigrationsApplyOnPostgresTest {

    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration");

    /*
     * postgres:16-alpine, comme les autres tests Testcontainers du depot.
     * recommendation-service ne declare aucune colonne geometrique -- verifie par
     * `grep -rn "geometry\|geography\|postgis" src/main/resources/db/migration`,
     * zero resultat -- donc l'image PostGIS, plus lourde, est inutile ici.
     */
    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))
                    .withDatabaseName("recommendation_migrations")
                    .withUsername("yeyamo_test")
                    .withPassword("yeyamo_test");

    /**
     * Vrai seulement si Docker repond. Toute erreur vaut « absent » : ce test
     * doit etre ignore sur une machine sans Docker, jamais rouge.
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
        Flyway flyway = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                // Une base jetable et vide : rien a adopter, et rien a effacer --
                // `cleanDisabled` reste vrai, le defaut de Flyway.
                .baselineOnMigrate(false)
                .load();

        MigrateResult first = flyway.migrate();

        assertTrue(first.success, "Flyway a refuse une migration");
        assertFalse(first.migrations.isEmpty(), "aucune migration appliquee : mauvais emplacement ?");
        assertEquals(migrationFileCount(), first.migrationsExecuted,
                "Flyway n'a pas applique autant de migrations qu'il y a de fichiers V*.sql : "
                        + "un fichier mal nomme est ignore en silence");

        // Les sommes de controle sont coherentes avec les fichiers livres.
        flyway.validate();

        // Et rien ne se rejoue : une migration deja appliquee reste appliquee.
        assertEquals(0, flyway.migrate().migrationsExecuted,
                "une seconde execution a rejoue une migration");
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

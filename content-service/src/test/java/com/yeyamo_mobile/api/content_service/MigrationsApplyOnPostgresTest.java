package com.yeyamo_mobile.api.content_service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * H2 0.3 - Toutes les migrations, depuis une base VIDE, sur un vrai PostgreSQL.
 *
 * <p><strong>Pourquoi il ne tourne pas tout seul.</strong> Il faut un vrai
 * PostgreSQL : H2 refuse {@code TIMESTAMPTZ}, employe par {@code V1}, qui est
 * deja appliquee en production donc immuable. Le faire demarrer seul exigerait
 * Testcontainers -- une dependance nouvelle, interdite -- ou un serveur, qu'il
 * n'y a pas dans l'integration continue. Il s'active donc sur une variable
 * d'environnement : {@code YEYAMO_TEST_PG_URL}, avec
 * {@code YEYAMO_TEST_PG_USER} et {@code YEYAMO_TEST_PG_PASSWORD}. Sans elle, il
 * est ignore, et c'est {@code MigrationTablesExistTest} qui garde la porte a
 * chaque build.</p>
 *
 * <p><strong>Garde-fou.</strong> Ce test CREE des tables. Il refuse toute base
 * dont le nom ne contient pas « test » : pointer par megarde une base de
 * production la modifierait. Le refus est une assertion, pas un avertissement.</p>
 *
 * <p>A lancer sur le serveur, base d'essai vide :
 * {@code mvn -pl content-service -Dtest=MigrationsApplyOnPostgresTest test}</p>
 */
@EnabledIfEnvironmentVariable(named = "YEYAMO_TEST_PG_URL", matches = ".+")
class MigrationsApplyOnPostgresTest {

    @Test
    @DisplayName("toutes les migrations s'appliquent depuis une base vide")
    void everyMigrationAppliesFromAnEmptyDatabase() {
        String url = System.getenv("YEYAMO_TEST_PG_URL");
        String user = System.getenv("YEYAMO_TEST_PG_USER");
        String password = System.getenv("YEYAMO_TEST_PG_PASSWORD");

        assertTrue(url.toLowerCase(Locale.ROOT).contains("test"),
                "refus : ce test cree des tables, la base visee doit porter « test » dans son nom");

        MigrateResult result = Flyway.configure()
                .dataSource(url, user, password)
                .locations("classpath:db/migration")
                // Une base d'essai vide : rien a adopter, et surtout rien a
                // effacer -- `cleanDisabled` reste vrai, le defaut de Flyway.
                .baselineOnMigrate(false)
                .load()
                .migrate();

        assertTrue(result.success, "Flyway a refuse une migration");
        assertFalse(result.migrations.isEmpty(), "aucune migration appliquee : mauvais emplacement ?");
    }
}

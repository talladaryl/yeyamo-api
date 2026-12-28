package com.yeyamo_mobile.api.recommendation_service;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * AP 2.1 - Chaque migration ne touche que des tables qui existent vraiment.
 *
 * <p>Le meme garde-fou que celui de content-service, discovery-service et
 * feed-service, ajoute a recommendation-service parce que {@code V9} y ajoute une
 * colonne. L'incident qui l'a motive est rappele ci-dessous : il s'est produit
 * ailleurs, mais rien n'en protegeait ce service-ci.</p>
 *
 * <p><strong>L'incident d'origine.</strong>
 *
 * <p><strong>L'incident.</strong> {@code V18__post_reference_state.sql} visait
 * {@code posts}. La vraie table est {@code content_posts}
 * ({@code V1__create_content_schema.sql:1}, {@code PostEntity:4}). Flyway a
 * echoue au demarrage -- « relation "posts" does not exist » -- et
 * content-service a redemarre en boucle pendant des heures.</p>
 *
 * <p><strong>Pourquoi les tests etaient verts.</strong> Le profil de test pose
 * {@code spring.flyway.enabled=false} et laisse Hibernate creer le schema
 * ({@code ddl-auto}) : AUCUN test n'executait les migrations. Et les executer
 * sur H2 est impossible ici -- {@code V1} emploie {@code TIMESTAMPTZ}, que H2
 * refuse (« Type de donnees inconnu »), et {@code V1} est deja appliquee en
 * production, donc immuable.</p>
 *
 * <p><strong>Ce que ce test fait a la place.</strong> Il lit les migrations dans
 * leur ordre d'application et verifie que chaque {@code ALTER TABLE}, chaque
 * {@code CREATE INDEX ... ON} et chaque {@code INSERT INTO} designe une table
 * qu'une migration PRECEDENTE cree. C'est exactement le defaut qui a casse la
 * production, et cette verification ne depend ni d'une base, ni d'un dialecte,
 * ni d'une dependance nouvelle : elle tourne partout, en quelques
 * millisecondes.</p>
 *
 * <p>Un test qui applique vraiment les migrations sur PostgreSQL existe a cote
 * ({@code MigrationsApplyOnPostgresTest}) : depuis le 27/12 il part d'un conteneur
 * Testcontainers, en portee test uniquement, et se desactive proprement quand
 * Docker est absent. Celui-ci, lui, tourne a chaque build, partout, sans Docker :
 * c'est lui le garde-fou permanent.</p>
 */
class MigrationTablesExistTest {

    private static final Path MIGRATIONS = Path.of("src/main/resources/db/migration");

    private static final Pattern CREATE_TABLE = Pattern.compile(
            "CREATE\\s+TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?([a-z_][a-z0-9_]*)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ALTER_TABLE = Pattern.compile(
            "ALTER\\s+TABLE\\s+(?:IF\\s+EXISTS\\s+)?([a-z_][a-z0-9_]*)", Pattern.CASE_INSENSITIVE);
    private static final Pattern CREATE_INDEX = Pattern.compile(
            "CREATE\\s+(?:UNIQUE\\s+)?INDEX\\s+(?:CONCURRENTLY\\s+)?(?:IF\\s+NOT\\s+EXISTS\\s+)?"
                    + "[a-z_][a-z0-9_]*\\s+ON\\s+([a-z_][a-z0-9_]*)", Pattern.CASE_INSENSITIVE);
    private static final Pattern INSERT_INTO = Pattern.compile(
            "INSERT\\s+INTO\\s+([a-z_][a-z0-9_]*)", Pattern.CASE_INSENSITIVE);

    @Test
    @DisplayName("aucune migration ne touche une table qu'aucune migration precedente ne cree")
    void everyMigrationTouchesOnlyTablesThatExist() throws IOException {
        Set<String> created = new LinkedHashSet<>();
        // La table d'historique de Flyway existe avant toute migration.
        created.add("flyway_schema_history");
        List<String> offenders = new ArrayList<>();

        for (Path migration : migrationsInApplicationOrder()) {
            String sql = statementsOf(migration);
            String name = migration.getFileName().toString();

            // Les creations d'abord : une migration peut creer puis indexer.
            for (String table : matches(CREATE_TABLE, sql)) {
                created.add(table);
            }
            for (Pattern pattern : List.of(ALTER_TABLE, CREATE_INDEX, INSERT_INTO)) {
                for (String table : matches(pattern, sql)) {
                    if (!created.contains(table)) {
                        offenders.add(name + " -> " + table);
                    }
                }
            }
        }

        assertTrue(created.size() > 1, "aucune migration lue : le test ne regarde pas le bon dossier");
        assertTrue(offenders.isEmpty(),
                "ces migrations designent une table qu'aucune migration precedente ne cree, "
                        + "Flyway echouera au demarrage : " + offenders);
    }

    /** Les migrations dans l'ordre ou Flyway les applique : V1, V2, ... V10, V11. */
    private List<Path> migrationsInApplicationOrder() throws IOException {
        if (!Files.isDirectory(MIGRATIONS)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(MIGRATIONS)) {
            return files
                    .filter(path -> path.getFileName().toString().endsWith(".sql"))
                    .sorted(Comparator.comparingInt(MigrationTablesExistTest::version))
                    .toList();
        }
    }

    /** Le numero de version d'un nom de fichier V12__quelque_chose.sql. */
    private static int version(Path migration) {
        Matcher matcher = Pattern.compile("^V(\\d+)__").matcher(migration.getFileName().toString());
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : Integer.MAX_VALUE;
    }

    /**
     * Les INSTRUCTIONS seules.
     *
     * <p>Les commentaires de ces fichiers citent souvent des noms de tables pour
     * expliquer une correction -- celui de V18 cite justement l'ancien nom --, et
     * les lire ferait trouver au test ce qu'il cherche a ecarter.</p>
     */
    private String statementsOf(Path migration) throws IOException {
        String sql = Files.readString(migration, StandardCharsets.UTF_8).replace("\r\n", "\n");
        StringBuilder statements = new StringBuilder();
        for (String line : sql.split("\n")) {
            if (line.strip().startsWith("--")) {
                continue;
            }
            int comment = line.indexOf("--");
            statements.append(comment >= 0 ? line.substring(0, comment) : line).append('\n');
        }
        return statements.toString();
    }

    private List<String> matches(Pattern pattern, String sql) {
        List<String> found = new ArrayList<>();
        Matcher matcher = pattern.matcher(sql);
        while (matcher.find()) {
            found.add(matcher.group(1).toLowerCase(Locale.ROOT));
        }
        return found;
    }
}

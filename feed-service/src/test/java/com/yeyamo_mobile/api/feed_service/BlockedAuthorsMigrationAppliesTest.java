package com.yeyamo_mobile.api.feed_service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * H1.2 - La migration des blocages s'applique vraiment, et deux fois de suite.
 *
 * <p><strong>Pourquoi ce test existe.</strong> feed-service desactive Flyway
 * dans ses tests ({@code spring.flyway.enabled=false}) et laisse Hibernate
 * creer le schema : AUCUN test n'executait jamais ses migrations. C'est
 * exactement ce trou qui a laisse passer, en T2-C, une migration de
 * notification-service refusee au demarrage en production. Une table creee par
 * Hibernate ne prouve rien sur le fichier SQL livre.</p>
 *
 * <p><strong>Ce qui n'est PAS verifiable ici.</strong> La chaine complete
 * V1 -> V12 : {@code V1__create_feed_schema.sql} et
 * {@code V7__feed_muted_authors.sql} emploient {@code TIMESTAMPTZ}, que H2
 * refuse, et ces fichiers sont deja appliques en production, donc immuables --
 * leur somme de controle est enregistree. Ce test porte donc sur le seul
 * fichier ajoute, celui qui peut encore echouer. La dette {@code TIMESTAMPTZ}
 * du depot reste ouverte.</p>
 */
class BlockedAuthorsMigrationAppliesTest {

    private static final Path MIGRATION =
            Path.of("src/main/resources/db/migration/V12__feed_blocked_authors.sql");

    @Test
    @DisplayName("la migration s'applique sur une base vierge, et son second passage ne change rien")
    void theMigrationAppliesAndIsIdempotent() throws IOException, SQLException {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8).replace("\r\n", "\n");
        String url = "jdbc:h2:mem:feed_blocked_authors_" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";

        try (Connection connection = DriverManager.getConnection(url, "sa", "");
                Statement statement = connection.createStatement()) {
            statement.execute(sql);
            // Rejouee : une migration doit pouvoir repasser sans echouer, parce
            // qu'un demarrage interrompu la rejoue.
            statement.execute(sql);

            statement.execute("INSERT INTO feed_blocked_authors (id, blocker_id, blocked_id, created_at)"
                    + " VALUES ('" + UUID.randomUUID() + "', 'a', 'b', CURRENT_TIMESTAMP)");
            try (ResultSet rows = statement.executeQuery(
                    "SELECT COUNT(*) FROM feed_blocked_authors WHERE blocker_id = 'a'")) {
                assertTrue(rows.next());
                assertEquals(1, rows.getInt(1));
            }
        }
    }

    /** Les conventions du depot, verifiees sur le texte meme du fichier. */
    @Test
    @DisplayName("la migration respecte les conventions : pas de TIMESTAMPTZ, pas d'index partiel, aucune suppression")
    void theMigrationFollowsTheConventions() throws IOException {
        String sql = Files.readString(MIGRATION, StandardCharsets.UTF_8).replace("\r\n", "\n");
        String statements = sql.lines()
                .filter(line -> !line.trim().startsWith("--"))
                .reduce("", (left, right) -> left + "\n" + right)
                .toUpperCase(java.util.Locale.ROOT);

        assertTrue(!statements.contains("TIMESTAMPTZ"),
                "TIMESTAMPTZ n'est pas portable : H2 le refuse");
        assertTrue(statements.contains("TIMESTAMP WITH TIME ZONE"),
                "la date doit porter son fuseau");
        assertTrue(!statements.contains("DELETE") && !statements.contains("TRUNCATE"),
                "une migration ne supprime jamais de donnees");
        assertTrue(!statements.contains("CREATE INDEX") || !statements.contains(" WHERE "),
                "H2 n'a pas d'index partiel");
        assertTrue(statements.contains("IF NOT EXISTS"), "la migration doit etre idempotente");
    }
}

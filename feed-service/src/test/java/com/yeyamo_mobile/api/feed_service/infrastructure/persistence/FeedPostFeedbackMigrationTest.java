package com.yeyamo_mobile.api.feed_service.infrastructure.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

/**
 * V9, exécutée pour de vrai.
 *
 * <p>Même approche que {@link FeedProjectionLocationMigrationTest} : le script
 * est joué sur H2 en mode PostgreSQL, parce qu'une migration qui ne compile pas
 * ne se découvre autrement qu'au démarrage du conteneur.</p>
 */
class FeedPostFeedbackMigrationTest {

    @Test
    void createsTheFeedbackTableTheExclusionIndexAndTheEditMark() throws Exception {
        try (Connection connection = DriverManager.getConnection(
                "jdbc:h2:mem:feed_post_feedback;MODE=PostgreSQL;DB_CLOSE_DELAY=-1")) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE feed_posts (post_id UUID PRIMARY KEY)");
            }

            ScriptUtils.executeSqlScript(connection,
                    new ClassPathResource("db/migration/V9__feed_post_feedback.sql"));

            // Les colonnes que PostFeedbackEntity lit.
            for (String column : new String[] { "ID", "VIEWER_ID", "POST_ID", "FEEDBACK_SIGNAL", "CREATED_AT",
                    "UPDATED_AT" }) {
                assertTrue(columnExists(connection, "FEED_POST_FEEDBACK", column), column);
            }
            // La colonne que la projection lit pour afficher « Modifié ».
            assertTrue(columnExists(connection, "FEED_POSTS", "EDITED_AT"));
            assertTrue(indexExists(connection, "IDX_FEED_POST_FEEDBACK_EXCLUSION"));
        }
    }

    @Test
    void oneViewerCannotHoldTwoOpinionsOnTheSamePost() throws Exception {
        try (Connection connection = DriverManager.getConnection(
                "jdbc:h2:mem:feed_post_feedback_unique;MODE=PostgreSQL;DB_CLOSE_DELAY=-1")) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE feed_posts (post_id UUID PRIMARY KEY)");
            }
            ScriptUtils.executeSqlScript(connection,
                    new ClassPathResource("db/migration/V9__feed_post_feedback.sql"));
            UUID post = UUID.randomUUID();
            insert(connection, "viewer-1", post, "NOT_INTERESTED");

            // La contrainte est ce qui garantit « le dernier avis gagne » : sans
            // elle, un avis répété s'accumulerait et l'exclusion deviendrait
            // impossible à annuler.
            assertThrows(SQLException.class, () -> insert(connection, "viewer-1", post, "INTERESTED"));

            // Un autre porteur, lui, garde son propre avis.
            insert(connection, "viewer-2", post, "INTERESTED");
            assertEquals(2, count(connection, post));
        }
    }

    private void insert(Connection connection, String viewer, UUID post, String signal) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO feed_post_feedback"
                    + " (id, viewer_id, post_id, feedback_signal, created_at, updated_at)"
                    + " VALUES ('" + UUID.randomUUID() + "', '" + viewer + "', '" + post + "', '" + signal
                    + "', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
        }
    }

    private int count(Connection connection, UUID post) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(
                        "SELECT COUNT(*) FROM feed_post_feedback WHERE post_id = '" + post + "'")) {
            rows.next();
            return rows.getInt(1);
        }
    }

    private boolean columnExists(Connection connection, String table, String column) throws SQLException {
        try (ResultSet columns = connection.getMetaData().getColumns(null, null, table, column)) {
            return columns.next();
        }
    }

    private boolean indexExists(Connection connection, String name) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(
                        "SELECT COUNT(*) FROM INFORMATION_SCHEMA.INDEXES WHERE INDEX_NAME = '" + name + "'")) {
            rows.next();
            return rows.getInt(1) > 0;
        }
    }
}

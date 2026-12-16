package com.yeyamo_mobile.api.feed_service.infrastructure.persistence;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

/**
 * La colonne que lit {@code FeedPostEntity.referenceTitle} existe (C6 0.3).
 *
 * <p>Meme garde que pour les colonnes de localisation : une projection qui lit
 * une colonne absente ne tombe qu'au demarrage, en production.</p>
 */
class FeedReferenceTitleMigrationTest {

    @Test
    void addsTheReferenceTitleColumnReadByFeedPostEntity() throws Exception {
        try (Connection connection = DriverManager.getConnection(
                "jdbc:h2:mem:feed_reference_title;MODE=PostgreSQL;DB_CLOSE_DELAY=-1")) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE feed_posts (post_id UUID PRIMARY KEY)");
            }

            ScriptUtils.executeSqlScript(connection,
                    new ClassPathResource("db/migration/V11__feed_reference_title.sql"));

            try (ResultSet columns = connection.getMetaData().getColumns(null, null, "FEED_POSTS", "REFERENCE_TITLE")) {
                assertTrue(columns.next(), "Missing feed_posts.reference_title");
            }

            // Nullable : les lignes deja projetees restent valides.
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("INSERT INTO feed_posts (post_id) VALUES (RANDOM_UUID())");
            }
        }
    }
}

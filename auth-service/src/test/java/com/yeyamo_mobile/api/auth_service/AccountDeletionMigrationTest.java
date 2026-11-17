package com.yeyamo_mobile.api.auth_service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
 * V7, exécutée pour de vrai.
 *
 * <p>Jouée sur H2 en mode PostgreSQL, comme les tests de migration de
 * feed-service : une migration qui ne compile pas ne se découvre autrement
 * qu'au démarrage du conteneur. Elle vérifie en particulier les deux points
 * qui bloqueraient l'effacement : la contrainte {@code NOT NULL} levée sur
 * {@code password_hash}, et l'unicité de l'empreinte du jeton de
 * réactivation.</p>
 */
class AccountDeletionMigrationTest {

    @Test
    void addsTheDatesTheCodesAndTheReactivationTokens() throws Exception {
        try (Connection connection = open("account_deletion_v7")) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V7__account_deletion.sql"));

            for (String column : new String[] { "DELETION_REQUESTED_AT", "DELETION_SCHEDULED_AT" }) {
                assertTrue(columnExists(connection, "USERS", column), column);
            }
            for (String column : new String[] { "USER_ID", "CODE_HASH", "EXPIRES_AT", "ATTEMPTS", "SENT_COUNT",
                    "WINDOW_STARTED_AT", "LAST_SENT_AT", "CONSUMED_AT", "CREATED_AT" }) {
                assertTrue(columnExists(connection, "ACCOUNT_DELETION_CODES", column), column);
            }
            for (String column : new String[] { "ID", "USER_ID", "TOKEN_HASH", "EXPIRES_AT", "CONSUMED_AT",
                    "CREATED_AT" }) {
                assertTrue(columnExists(connection, "ACCOUNT_REACTIVATION_TOKENS", column), column);
            }
        }
    }

    @Test
    void releasesThePasswordHashSoAnAccountCanBeErased() throws Exception {
        try (Connection connection = open("account_deletion_v7_nullable")) {
            // Avant V7, la colonne est NOT NULL : l'effacement ne pourrait pas
            // retirer l'empreinte.
            assertThrows(SQLException.class, () -> insertUserWithoutPassword(connection, 1L));

            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V7__account_deletion.sql"));

            insertUserWithoutPassword(connection, 2L);
            assertEquals(1, countUsersWithoutPassword(connection));
        }
    }

    @Test
    void oneReactivationTokenHashCannotBeStoredTwice() throws Exception {
        try (Connection connection = open("account_deletion_v7_unique")) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V7__account_deletion.sql"));
            insertUserWithoutPassword(connection, 7L);
            insertToken(connection, 7L, "same-hash");

            // L'unicité est ce qui rend le jeton inimitable : deux lignes de
            // même empreinte rendraient la consommation ambiguë.
            assertThrows(SQLException.class, () -> insertToken(connection, 7L, "same-hash"));
        }
    }

    // ---- outillage --------------------------------------------------------

    /** Le schéma minimal d'avant V7 : users tel que V1 le crée. */
    private Connection open(String name) throws SQLException {
        Connection connection = DriverManager.getConnection(
                "jdbc:h2:mem:" + name + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE users (
                      id BIGINT PRIMARY KEY, phone VARCHAR(255) UNIQUE, email VARCHAR(255) UNIQUE,
                      password_hash VARCHAR(255) NOT NULL, status VARCHAR(30) NOT NULL,
                      created_at TIMESTAMP NOT NULL, last_login_at TIMESTAMP WITH TIME ZONE,
                      email_verified_at TIMESTAMP WITH TIME ZONE)
                    """);
        }
        return connection;
    }

    private void insertUserWithoutPassword(Connection connection, long id) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO users (id, status, created_at) VALUES ("
                    + id + ", 'DELETED', CURRENT_TIMESTAMP)");
        }
    }

    private void insertToken(Connection connection, long userId, String hash) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("INSERT INTO account_reactivation_tokens"
                    + " (id, user_id, token_hash, expires_at, created_at) VALUES ('"
                    + java.util.UUID.randomUUID() + "', " + userId + ", '" + hash
                    + "', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
        }
    }

    private int countUsersWithoutPassword(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(
                        "SELECT COUNT(*) FROM users WHERE password_hash IS NULL")) {
            rows.next();
            return rows.getInt(1);
        }
    }

    private boolean columnExists(Connection connection, String table, String column) throws SQLException {
        try (ResultSet columns = connection.getMetaData().getColumns(null, null, table, column)) {
            return columns.next();
        }
    }
}

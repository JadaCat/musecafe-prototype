package com.musecafe.support;

import com.musecafe.middleware.data.DatabaseConnection;
import com.musecafe.middleware.transaction.JdbcTransactionManager;
import com.musecafe.middleware.transaction.TransactionalJdbcExecutor;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

/**
 * A private in-memory H2 database per test, initialised from the production {@code schema.sql}.
 * Connections come from the original URL-based {@link DatabaseConnection}; business code still reaches the
 * database only through {@link JdbcTransactionManager}.
 */
public final class TestDatabase {

    private final String url;
    private final DatabaseConnection databaseConnection;
    private final JdbcTransactionManager transactionManager;
    private final TransactionalJdbcExecutor executor;
    /** Keeps the in-memory database alive for the lifetime of the test. */
    private final Connection keepAlive;

    public TestDatabase() {
        this.url = "jdbc:h2:mem:musecafe-test-" + UUID.randomUUID() + ";LOCK_TIMEOUT=10000";
        this.databaseConnection = new DatabaseConnection(url, "sa", "");
        this.keepAlive = databaseConnection.getConnection();
        runSchema();
        this.transactionManager = new JdbcTransactionManager(databaseConnection);
        this.executor = new TransactionalJdbcExecutor(transactionManager);
    }

    public DatabaseConnection databaseConnection() {
        return databaseConnection;
    }

    public JdbcTransactionManager transactionManager() {
        return transactionManager;
    }

    public TransactionalJdbcExecutor executor() {
        return executor;
    }

    /** Opens an independent auto-commit connection for ASSERTIONS only (sees committed data only). */
    public Connection rawConnection() {
        return databaseConnection.getConnection();
    }

    public void close() {
        try {
            keepAlive.close();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private void runSchema() {
        String sql;
        try (InputStream in = TestDatabase.class.getResourceAsStream("/schema.sql")) {
            if (in == null) {
                throw new IllegalStateException("schema.sql not found on the class path");
            }
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        StringBuilder withoutComments = new StringBuilder();
        for (String line : sql.split("\\R")) {
            if (!line.strip().startsWith("--")) {
                withoutComments.append(line).append('\n');
            }
        }
        try (Statement statement = keepAlive.createStatement()) {
            for (String part : withoutComments.toString().split(";")) {
                if (!part.isBlank()) {
                    statement.execute(part);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to apply schema.sql", e);
        }
    }
}

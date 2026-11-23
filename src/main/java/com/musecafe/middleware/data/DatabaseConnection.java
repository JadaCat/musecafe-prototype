package com.musecafe.middleware.data;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Objects;
import javax.sql.DataSource;

/**
 * JDBC connection configuration (UML D1).
 * <p>
 * Connections are obtained either from a {@link DataSource} (the application uses the Spring Boot connection pool)
 * or, with the original URL constructor, directly from {@link DriverManager}. Callers must not use connections from
 * here for business work: the {@code JdbcTransactionManager} is the only caller, and it binds exactly one connection
 * to each logical transaction (IC1).
 */
public class DatabaseConnection {

    private String url;
    private String username;
    private String password;
    private DataSource dataSource;

    public DatabaseConnection(String url, String username, String password) {
        this.url = Objects.requireNonNull(url, "url");
        this.username = username;
        this.password = password;
    }

    /** Uses an externally managed data source (for example the Spring Boot connection pool). */
    public DatabaseConnection(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    /**
     * Opens a new JDBC connection (or borrows one from the pool). The caller owns it and must close it.
     *
     * @throws PersistenceException if no connection can be obtained
     */
    public Connection getConnection() {
        try {
            if (dataSource != null) {
                return dataSource.getConnection();
            }
            return DriverManager.getConnection(url, username, password);
        } catch (SQLException e) {
            throw new PersistenceException("Unable to open database connection", e);
        }
    }

    /**
     * PLACEHOLDER (PH-04, narrowed): this class owns no pool. With a {@link DataSource} the pool belongs to whoever
     * created it (Spring Boot closes it on shutdown); with the URL constructor every connection is closed by the
     * transaction manager. There is nothing to release here.
     */
    public void close() {
        // Intentionally empty: no resources are held (see Javadoc).
    }
}

package com.musecafe.middleware.data;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Objects;

/** JDBC connection configuration (UML D1). */
public class DatabaseConnection {

    private String url;
    private String username;
    private String password;

    public DatabaseConnection(String url, String username, String password) {
        this.url = Objects.requireNonNull(url, "url");
        this.username = username;
        this.password = password;
    }

    /**
     * Opens a new JDBC connection. Requires a JDBC driver on the class path at run time.
     * Binding one connection per transaction is part of the persistence implementation (IC1).
     */
    public Connection getConnection() {
        try {
            return DriverManager.getConnection(url, username, password);
        } catch (SQLException e) {
            throw new IllegalStateException("Unable to open database connection", e);
        }
    }

    /**
     * PLACEHOLDER (IC1): this class holds no pooled connection in the structural phase, so there is
     * nothing to release. A pooled implementation would close the pool here.
     */
    public void close() {
        // Intentionally empty: no resources are held (see Javadoc).
    }
}

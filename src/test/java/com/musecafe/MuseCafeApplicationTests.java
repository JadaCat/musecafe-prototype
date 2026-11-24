package com.musecafe;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.middleware.transaction.JdbcTransactionManager;
import com.musecafe.middleware.transaction.TransactionManager;
import java.sql.Connection;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

/**
 * Smoke test: the Spring application context loads with the Milestone 1 persistence wiring, against an isolated
 * in-memory H2 database (src/test/resources/config/application.properties), never the developer database in
 * {@code ./data}.
 */
@SpringBootTest
class MuseCafeApplicationTests {

    @Autowired
    private Environment environment;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private TransactionManager transactionManager;

    @Test
    void contextLoadsOnAnIsolatedInMemoryDatabase() throws Exception {
        String url = environment.getProperty("spring.datasource.url");
        assertTrue(url != null && url.startsWith("jdbc:h2:mem:"), "tests must use an in-memory database: " + url);
        assertFalse(url.contains("./data") || url.contains("musecafedb"), "tests must not use ./data/musecafedb: " + url);

        try (Connection connection = dataSource.getConnection()) {
            String actual = connection.getMetaData().getURL();
            assertTrue(actual.startsWith("jdbc:h2:mem:"), "the pool is connected to an in-memory database: " + actual);
        }
        assertTrue(transactionManager instanceof JdbcTransactionManager, "the custom transaction manager is wired in");
    }
}

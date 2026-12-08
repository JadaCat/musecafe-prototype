package com.musecafe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.account.model.UserAccount;
import com.musecafe.account.repository.UserAccountRepository;
import com.musecafe.account.service.AccountService;
import com.musecafe.account.service.AccountSummary;
import com.musecafe.common.Role;
import com.musecafe.middleware.security.PasswordHasher;
import com.musecafe.middleware.transaction.JdbcTransactionManager;
import com.musecafe.middleware.transaction.TransactionManager;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Milestone 1 acceptance check: an account registered through the real Spring-wired {@link AccountService} is still
 * there, unchanged, after the application context is shut down and started again on the same H2 database file.
 * <p>
 * The database is written to {@code target/restart-test-db/} (not the developer database in {@code ./data}) and is
 * left in place after the test so it can be inspected in the H2 console.
 */
class PersistenceAcrossRestartTest {

    private static ConfigurableApplicationContext start(Path dbFile) {
        // Passed as command-line arguments: they override application.properties, whereas
        // SpringApplicationBuilder.properties(...) only sets defaults that application.properties would override.
        return new SpringApplicationBuilder(MuseCafeApplication.class)
                .web(WebApplicationType.NONE)
                .run("--spring.datasource.url=jdbc:h2:file:" + dbFile.toAbsolutePath() + ";LOCK_TIMEOUT=10000",
                        "--spring.h2.console.enabled=false");
    }

    @Test
    void registrationSurvivesAnApplicationRestart() throws Exception {
        Path dir = Path.of("target", "restart-test-db");
        Files.createDirectories(dir);
        Path dbFile = dir.resolve("musecafe-" + UUID.randomUUID());
        String email = "restart-" + UUID.randomUUID() + "@example.com";

        UUID accountId;
        UUID customerId;
        LocalDateTime createdAt;
        LocalDateTime updatedAt;
        try (ConfigurableApplicationContext first = start(dbFile)) {
            TransactionManager tm = first.getBean(TransactionManager.class);
            assertTrue(tm instanceof JdbcTransactionManager, "the custom transaction manager is the one wired in");

            String url = first.getEnvironment().getProperty("spring.datasource.url");
            assertTrue(url != null && url.contains(dbFile.getFileName().toString()),
                    "the test must use its own database file, not ./data: " + url);

            AccountService accounts = first.getBean(AccountService.class);
            accountId = accounts.registerCustomer(email, "Restart-Pass-1", "Ada", "Lovelace", "555-0142");
            customerId = accounts.getAccountSummary(accountId).getCustomerId();
            UserAccount stored = first.getBean(UserAccountRepository.class).findById(accountId).orElseThrow();
            createdAt = stored.getCreatedAt();
            updatedAt = stored.getUpdatedAt();
        }

        try (ConfigurableApplicationContext second = start(dbFile)) {
            AccountService accounts = second.getBean(AccountService.class);
            AccountSummary summary = accounts.getAccountSummary(accountId);
            assertEquals(email, summary.getEmail());
            assertEquals("Ada Lovelace", summary.getDisplayName());
            assertEquals(customerId, summary.getCustomerId());
            assertEquals(Set.of(Role.CUSTOMER), summary.getRoles());
            assertTrue(summary.isActive());

            UserAccount reloaded = second.getBean(UserAccountRepository.class).findByEmail(email).orElseThrow();
            assertEquals(accountId, reloaded.getId(), "UUID preserved across restart");
            assertEquals(createdAt, reloaded.getCreatedAt(), "createdAt preserved across restart");
            assertEquals(updatedAt, reloaded.getUpdatedAt(), "updatedAt preserved across restart");
            assertTrue(reloaded.matchesPassword("Restart-Pass-1", second.getBean(PasswordHasher.class)));
        }
    }
}

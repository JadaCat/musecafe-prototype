package com.musecafe.menu.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.common.Money;
import com.musecafe.common.NotFoundException;
import com.musecafe.common.ValidationException;
import com.musecafe.menu.repository.jdbc.JdbcMenuCategoryRepository;
import com.musecafe.menu.repository.jdbc.JdbcMenuItemRepository;
import com.musecafe.middleware.audit.AuditEntry;
import com.musecafe.middleware.audit.AuditLogger;
import com.musecafe.support.TestDatabase;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The existing {@link MenuServiceImpl} running on the real JDBC repositories and transaction manager. */
class MenuServicePersistenceTest {

    /** Audit logger whose next record() call can be made to throw, to force a failure after the writes. */
    static final class SwitchableAuditLogger implements AuditLogger {
        volatile RuntimeException failNext;
        volatile Error errorNext;
        final List<AuditEntry> entries = new ArrayList<>();

        @Override
        public synchronized void record(AuditEntry entry) {
            if (errorNext != null) {
                Error error = errorNext;
                errorNext = null;
                throw error;
            }
            if (failNext != null) {
                RuntimeException failure = failNext;
                failNext = null;
                throw failure;
            }
            entries.add(entry);
        }

        @Override
        public List<AuditEntry> findByTarget(String targetType, UUID targetId) {
            return List.of();
        }
    }

    private static final UUID MANAGER = UUID.randomUUID();

    private final TestDatabase db = new TestDatabase();
    private final SwitchableAuditLogger audit = new SwitchableAuditLogger();
    private final MenuServiceImpl service = new MenuServiceImpl(new JdbcMenuCategoryRepository(db.executor()),
            new JdbcMenuItemRepository(db.executor()), db.transactionManager(), audit);

    @AfterEach
    void tearDown() {
        db.transactionManager().rollbackActiveTransaction();
        db.close();
    }

    private static Money money(String amount) {
        return Money.of(new BigDecimal(amount));
    }

    @Test
    void createdItemsAreListedWithCategoryNamesAndExactPrices() {
        UUID bakery = service.createCategory("Bakery", null, 2, MANAGER);
        UUID coffee = service.createCategory("Coffee", null, 1, MANAGER);
        UUID croissant = service.addMenuItem(bakery, "Croissant", "Butter", money("3.50"), MANAGER);
        UUID flatWhite = service.addMenuItem(coffee, "Flat White", null, money("4.75"), MANAGER);

        List<MenuItemSummary> menu = service.listOrderableItems();
        assertEquals(List.of(flatWhite, croissant), menu.stream().map(MenuItemSummary::getMenuItemId).toList());
        assertEquals("Coffee", menu.get(0).getCategoryName());
        assertEquals(money("4.75"), menu.get(0).getPrice());
        assertTrue(menu.get(0).isOrderable());
        assertTrue(service.isOrderable(croissant));
        assertEquals("Bakery", service.getMenuItemSummary(croissant).getCategoryName());
        assertFalse(db.transactionManager().isTransactionActive());
        assertEquals(4, audit.entries.size(), "every change is audited");
    }

    @Test
    void priceAvailabilityAndRetirementChangesArePersisted() {
        UUID coffee = service.createCategory("Coffee", null, 1, MANAGER);
        UUID mocha = service.addMenuItem(coffee, "Mocha", null, money("4.95"), MANAGER);

        service.updatePrice(mocha, money("5.10"), MANAGER);
        assertEquals(money("5.10"), service.getMenuItemSummary(mocha).getPrice());

        service.setAvailability(mocha, false, MANAGER);
        assertFalse(service.isOrderable(mocha));
        assertTrue(service.listOrderableItems().isEmpty(), "an unavailable item is hidden from the menu");
        service.setAvailability(mocha, true, MANAGER);
        assertTrue(service.isOrderable(mocha));

        service.retireMenuItem(mocha, MANAGER);
        assertFalse(service.isOrderable(mocha));
        assertThrows(IllegalStateException.class, () -> service.setAvailability(mocha, true, MANAGER),
                "a retired item can never be made available again");
        assertFalse(service.isOrderable(mocha));
        assertFalse(service.isOrderable(UUID.randomUUID()), "an unknown item is not orderable");
    }

    @Test
    void invalidChangesAreRejectedAndWriteNothing() throws SQLException {
        assertThrows(NotFoundException.class,
                () -> service.addMenuItem(UUID.randomUUID(), "Orphan", null, money("1.00"), MANAGER));
        UUID coffee = service.createCategory("Coffee", null, 1, MANAGER);
        assertThrows(ValidationException.class, () -> service.addMenuItem(coffee, "Free", null, Money.zero(), MANAGER));
        assertThrows(NotFoundException.class, () -> service.updatePrice(UUID.randomUUID(), money("1.00"), MANAGER));
        assertEquals(0, committedItems());
        assertFalse(db.transactionManager().isTransactionActive());
    }

    @Test
    void failureAfterTheWriteRollsBackThePriceChange() {
        UUID coffee = service.createCategory("Coffee", null, 1, MANAGER);
        UUID mocha = service.addMenuItem(coffee, "Mocha", null, money("4.95"), MANAGER);

        audit.failNext = new IllegalStateException("audit store unavailable");
        assertThrows(IllegalStateException.class, () -> service.updatePrice(mocha, money("9.99"), MANAGER));
        assertEquals(money("4.95"), service.getMenuItemSummary(mocha).getPrice());
        assertFalse(db.transactionManager().isTransactionActive());
    }

    /**
     * Regression (same defect as fixed in AccountServiceImpl): an {@link Error} inside a menu transaction used to skip
     * the rollback in {@code MenuServiceImpl.inTransaction}, leaving the transaction bound to the thread with its
     * uncommitted writes; the next service call on that thread joined it and was never committed.
     */
    @Test
    void errorInsideAMenuTransactionRollsBackAndTheNextCallOnTheThreadCommits() throws SQLException {
        UUID coffee = service.createCategory("Coffee", null, 1, MANAGER);

        StackOverflowError error = new StackOverflowError("simulated");
        audit.errorNext = error;                                // thrown after the item row was written
        assertSame(error, assertThrows(StackOverflowError.class,
                () -> service.addMenuItem(coffee, "Mocha", null, money("4.95"), MANAGER)));

        assertFalse(db.transactionManager().isTransactionActive(), "no transaction is left bound to the thread");
        assertEquals(0, committedItems(), "the failed write was rolled back");

        service.addMenuItem(coffee, "Latte", null, money("4.25"), MANAGER);
        assertEquals(1, committedItems(), "the next call on the same thread commits on its own");
        assertFalse(db.transactionManager().isTransactionActive());
    }

    /** Counts COMMITTED rows through an independent connection. */
    private long committedItems() throws SQLException {
        try (Connection connection = db.rawConnection();
             PreparedStatement ps = connection.prepareStatement("SELECT COUNT(*) FROM MENU_ITEMS");
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getLong(1);
        }
    }
}

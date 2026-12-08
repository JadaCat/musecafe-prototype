package com.musecafe.menu.repository.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.common.Money;
import com.musecafe.menu.model.MenuCategory;
import com.musecafe.menu.model.MenuItem;
import com.musecafe.middleware.data.PersistenceException;
import com.musecafe.middleware.transaction.Transaction;
import com.musecafe.support.TestDatabase;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The menu JDBC repositories on a private in-memory H2 database initialised from the production schema.sql. */
class JdbcMenuRepositoryTest {

    private final TestDatabase db = new TestDatabase();
    private final JdbcMenuCategoryRepository categories = new JdbcMenuCategoryRepository(db.executor());
    private final JdbcMenuItemRepository items = new JdbcMenuItemRepository(db.executor());

    @AfterEach
    void tearDown() {
        db.transactionManager().rollbackActiveTransaction();
        db.close();
    }

    private static Money money(String amount) {
        return Money.of(new BigDecimal(amount));
    }

    private MenuCategory category(String name, int order) {
        return categories.save(new MenuCategory(name, name + " description", order));
    }

    private MenuItem item(MenuCategory category, String name, String price) {
        return items.save(new MenuItem(category.getId(), name, name + " description", money(price)));
    }

    @Test
    void categoryRoundTripKeepsEveryFieldAndUpdates() {
        MenuCategory saved = category("Coffee", 2);
        MenuCategory loaded = categories.findById(saved.getId()).orElseThrow();

        assertNotSame(saved, loaded, "every find builds a fresh object");
        assertEquals(saved.getId(), loaded.getId());
        assertEquals("Coffee", loaded.getName());
        assertEquals("Coffee description", loaded.getDescription());
        assertEquals(2, loaded.getDisplayOrder());
        assertTrue(loaded.isActive());
        assertEquals(saved.getCreatedAt(), loaded.getCreatedAt(), "nanosecond timestamps round-trip");
        assertEquals(saved.getUpdatedAt(), loaded.getUpdatedAt());

        loaded.rename("Espresso Bar");
        loaded.changeDisplayOrder(5);
        loaded.deactivate();
        categories.save(loaded);
        MenuCategory reloaded = categories.findById(saved.getId()).orElseThrow();
        assertEquals("Espresso Bar", reloaded.getName());
        assertEquals(5, reloaded.getDisplayOrder());
        assertFalse(reloaded.isActive());
        assertEquals(1, categories.findAll().size(), "an update never inserts a second row");
        assertTrue(categories.existsById(saved.getId()));
        assertFalse(categories.existsById(UUID.randomUUID()));
        assertTrue(categories.findById(UUID.randomUUID()).isEmpty());
    }

    @Test
    void categoriesAreListedInDisplayOrderAndFindActiveSkipsInactiveOnes() {
        MenuCategory bakery = category("Bakery", 3);
        MenuCategory coffee = category("Coffee", 1);
        MenuCategory tea = category("Tea", 2);
        tea.deactivate();
        categories.save(tea);

        assertEquals(List.of(coffee.getId(), tea.getId(), bakery.getId()),
                categories.findAll().stream().map(MenuCategory::getId).toList());
        assertEquals(List.of(coffee.getId(), bakery.getId()),
                categories.findActive().stream().map(MenuCategory::getId).toList());
    }

    @Test
    void itemRoundTripKeepsTheExactPriceAndEveryField() {
        MenuCategory coffee = category("Coffee", 1);
        MenuItem saved = item(coffee, "Cappuccino", "4.50");
        MenuItem loaded = items.findById(saved.getId()).orElseThrow();

        assertNotSame(saved, loaded);
        assertEquals(coffee.getId(), loaded.getCategoryId());
        assertEquals("Cappuccino", loaded.getName());
        assertEquals("Cappuccino description", loaded.getDescription());
        assertEquals("4.50", loaded.getPrice().getAmount().toPlainString(), "price keeps two decimals");
        assertTrue(loaded.isAvailable());
        assertTrue(loaded.isActive());
        assertEquals(saved.getCreatedAt(), loaded.getCreatedAt());
        assertEquals(saved.getUpdatedAt(), loaded.getUpdatedAt());

        MenuCategory tea = category("Tea", 2);
        loaded.changePrice(money("4.95"));
        loaded.updateDetails("Large Cappuccino", null);
        loaded.moveToCategory(tea.getId());
        loaded.markUnavailable();
        items.save(loaded);
        MenuItem reloaded = items.findById(saved.getId()).orElseThrow();
        assertEquals(money("4.95"), reloaded.getPrice());
        assertEquals("Large Cappuccino", reloaded.getName());
        assertEquals(null, reloaded.getDescription());
        assertEquals(tea.getId(), reloaded.getCategoryId());
        assertFalse(reloaded.isAvailable());
        assertEquals(1, items.findAll().size());
        assertTrue(items.existsById(saved.getId()));
        assertFalse(items.existsById(UUID.randomUUID()));
    }

    @Test
    void findOrderableReturnsExactlyTheOrderableItemsInMenuOrder() {
        MenuCategory bakery = category("Bakery", 2);
        MenuCategory coffee = category("Coffee", 1);
        MenuItem latte = item(coffee, "Latte", "4.25");
        MenuItem americano = item(coffee, "Americano", "3.25");
        MenuItem croissant = item(bakery, "Croissant", "3.50");
        MenuItem unavailable = item(coffee, "Cold Brew", "4.25");
        unavailable.markUnavailable();
        items.save(unavailable);
        MenuItem retired = item(bakery, "Scone", "3.00");
        retired.retire();
        items.save(retired);

        List<MenuItem> orderable = items.findOrderable();
        assertEquals(List.of(americano.getId(), latte.getId(), croissant.getId()),
                orderable.stream().map(MenuItem::getId).toList(),
                "category display order, then item name; unavailable and retired items excluded");
        assertTrue(orderable.stream().allMatch(MenuItem::isOrderable), "same rule as MenuItem.isOrderable()");
        assertEquals(5, items.findAll().size(), "findAll still returns every item");
    }

    @Test
    void theDatabaseRejectsInvalidRows() throws SQLException {
        MenuItem orphan = new MenuItem(UUID.randomUUID(), "No category", null, money("1.00"));
        assertThrows(PersistenceException.class, () -> items.save(orphan), "category foreign key");

        MenuCategory coffee = category("Coffee", 1);
        try (Connection connection = db.rawConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "INSERT INTO MENU_ITEMS (ID, CATEGORY_ID, NAME, PRICE, AVAILABLE, ACTIVE, CREATED_AT, UPDATED_AT) "
                             + "VALUES (?, ?, 'Bad', ?, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)")) {
            ps.setObject(1, UUID.randomUUID());
            ps.setObject(2, coffee.getId());
            ps.setBigDecimal(3, BigDecimal.ZERO);
            ps.setBoolean(4, true);
            ps.setBoolean(5, true);
            assertThrows(SQLException.class, ps::executeUpdate, "price must be above zero");
            ps.setObject(1, UUID.randomUUID());
            ps.setBigDecimal(3, BigDecimal.ONE);
            ps.setBoolean(4, true);
            ps.setBoolean(5, false);
            assertThrows(SQLException.class, ps::executeUpdate, "a retired item cannot be available");
        }
        assertEquals(0, countItems());
    }

    @Test
    void writesInsideATransactionAreRolledBackWithIt() throws SQLException {
        MenuCategory coffee = category("Coffee", 1);
        Transaction tx = db.transactionManager().begin();
        item(coffee, "Mocha", "4.95");
        db.transactionManager().rollback(tx);
        assertEquals(0, countItems());
        assertTrue(items.findOrderable().isEmpty());
    }

    @Test
    void findByIdInsideATransactionLocksTheItemRow() throws Exception {
        MenuCategory coffee = category("Coffee", 1);
        MenuItem mocha = item(coffee, "Mocha", "4.95");

        Transaction holder = db.transactionManager().begin();
        items.findById(mocha.getId()).orElseThrow();              // locks the row for this transaction
        CompletableFuture<Void> competitor = CompletableFuture.runAsync(() -> {
            Transaction tx = db.transactionManager().begin();
            MenuItem other = items.findById(mocha.getId()).orElseThrow();   // must wait for the holder
            other.changePrice(money("5.25"));
            items.save(other);
            db.transactionManager().commit(tx);
        });
        assertThrows(TimeoutException.class, () -> competitor.get(500, TimeUnit.MILLISECONDS),
                "the second read-modify-save waits for the first transaction");
        db.transactionManager().commit(holder);
        competitor.get(Duration.ofSeconds(10).toMillis(), TimeUnit.MILLISECONDS);
        assertEquals(money("5.25"), items.findById(mocha.getId()).orElseThrow().getPrice());
    }

    private long countItems() throws SQLException {
        try (Connection connection = db.rawConnection();
             PreparedStatement ps = connection.prepareStatement("SELECT COUNT(*) FROM MENU_ITEMS");
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getLong(1);
        }
    }
}

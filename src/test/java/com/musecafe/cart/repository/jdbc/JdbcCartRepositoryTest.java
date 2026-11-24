package com.musecafe.cart.repository.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.cart.CartTestFixture;
import com.musecafe.cart.model.Cart;
import com.musecafe.cart.model.CartItem;
import com.musecafe.cart.model.CartStatus;
import com.musecafe.cart.repository.CartConflictException;
import com.musecafe.middleware.data.PersistenceException;
import com.musecafe.middleware.transaction.Transaction;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** {@link JdbcCartRepository} on a private in-memory H2 database initialised from the production schema.sql. */
class JdbcCartRepositoryTest {

    private final CartTestFixture fx = new CartTestFixture();
    private final JdbcCartRepository carts = fx.carts;

    @AfterEach
    void tearDown() {
        fx.close();
    }

    @Test
    void cartWithLinesRoundTripsAndSaveReplacesTheLines() {
        UUID customer = fx.customer();
        UUID latte = fx.menuItem("Latte", "4.25");
        UUID muffin = fx.menuItem("Muffin", "3.25");
        Cart cart = new Cart(customer);
        cart.addItem(latte, 2);
        cart.addItem(muffin, 1);
        carts.save(cart);

        Cart loaded = carts.findOpenByCustomer(customer).orElseThrow();
        assertNotSame(cart, loaded);
        assertEquals(cart.getId(), loaded.getId());
        assertEquals(customer, loaded.getCustomerId());
        assertEquals(CartStatus.OPEN, loaded.getStatus());
        assertEquals(List.of(latte, muffin), loaded.getItems().stream().map(CartItem::getMenuItemId).toList());
        assertEquals(2, loaded.findItem(latte).orElseThrow().getQuantity());
        assertEquals(cart.findItem(latte).orElseThrow().getAddedAt(), loaded.findItem(latte).orElseThrow().getAddedAt());
        assertEquals(cart.getCreatedAt(), loaded.getCreatedAt());

        loaded.setQuantity(latte, 5);
        loaded.removeItem(muffin);
        carts.save(loaded);
        Cart reloaded = carts.findById(cart.getId()).orElseThrow();
        assertEquals(1, reloaded.getItems().size());
        assertEquals(5, reloaded.findItem(latte).orElseThrow().getQuantity());
        assertEquals(1, carts.findAll().size(), "an update never inserts a second cart");
        assertTrue(carts.existsById(cart.getId()));
        assertFalse(carts.existsById(UUID.randomUUID()));
        assertTrue(carts.findOpenByCustomer(fx.customer()).isEmpty(), "another customer has no cart");
    }

    @Test
    void theDatabaseAllowsOnlyOneOpenCartPerCustomer() {
        UUID customer = fx.customer();
        carts.save(new Cart(customer));
        CartConflictException conflict = assertThrows(CartConflictException.class, () -> carts.save(new Cart(customer)));
        assertTrue(conflict.getMessage().contains("already has an open cart"));
        assertEquals(1, carts.findAll().size());

        Cart checkedOut = new Cart(UUID.randomUUID(), customer, CartStatus.CHECKED_OUT, List.of(),
                java.time.LocalDateTime.now(), java.time.LocalDateTime.now());
        carts.save(checkedOut);                                  // closed carts do not count
        assertEquals(2, carts.findAll().size());
    }

    @Test
    void foreignKeysAndQuantityChecksAreEnforced() throws SQLException {
        assertThrows(PersistenceException.class, () -> carts.save(new Cart(UUID.randomUUID())),
                "the customer must exist");
        Cart cart = new Cart(fx.customer());
        cart.addItem(UUID.randomUUID(), 1);
        assertThrows(PersistenceException.class, () -> carts.save(cart), "the menu item must exist");
        assertTrue(carts.findAll().isEmpty(), "the failed save left nothing behind");

        Cart valid = carts.save(new Cart(fx.customer()));
        UUID latte = fx.menuItem("Latte", "4.25");
        try (Connection connection = fx.db.rawConnection();
             PreparedStatement ps = connection.prepareStatement(
                     "INSERT INTO CART_ITEMS (CART_ID, MENU_ITEM_ID, QUANTITY, ADDED_AT) VALUES (?, ?, ?, CURRENT_TIMESTAMP)")) {
            ps.setObject(1, valid.getId());
            ps.setObject(2, latte);
            ps.setInt(3, 100);
            assertThrows(SQLException.class, ps::executeUpdate, "quantity at most 99");
            ps.setInt(3, 0);
            assertThrows(SQLException.class, ps::executeUpdate, "quantity at least 1");
        }
    }

    @Test
    void findOpenByCustomerInsideATransactionLocksTheCart() throws Exception {
        UUID customer = fx.customer();
        UUID latte = fx.menuItem("Latte", "4.25");
        carts.save(new Cart(customer));

        Transaction holder = fx.db.transactionManager().begin();
        carts.findOpenByCustomer(customer).orElseThrow();
        CompletableFuture<Void> competitor = CompletableFuture.runAsync(() -> {
            Transaction tx = fx.db.transactionManager().begin();
            Cart other = carts.findOpenByCustomer(customer).orElseThrow();   // waits for the holder
            other.addItem(latte, 1);
            carts.save(other);
            fx.db.transactionManager().commit(tx);
        });
        assertThrows(TimeoutException.class, () -> competitor.get(500, TimeUnit.MILLISECONDS));
        fx.db.transactionManager().commit(holder);
        competitor.get(10, TimeUnit.SECONDS);
        assertEquals(1, carts.findOpenByCustomer(customer).orElseThrow().getItemCount());
    }
}

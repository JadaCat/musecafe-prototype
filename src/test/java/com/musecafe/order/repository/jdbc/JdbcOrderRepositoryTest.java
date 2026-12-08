package com.musecafe.order.repository.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.cart.model.Cart;
import com.musecafe.cart.model.CartStatus;
import com.musecafe.common.Money;
import com.musecafe.common.PayableType;
import com.musecafe.middleware.transaction.Transaction;
import com.musecafe.order.OrderTestFixture;
import com.musecafe.order.model.Order;
import com.musecafe.order.model.OrderItem;
import com.musecafe.order.model.OrderStatus;
import com.musecafe.order.repository.OrderConflictException;
import com.musecafe.payment.service.PaymentRequest;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** {@link JdbcOrderRepository} on a private in-memory H2 database initialised from the production schema.sql. */
class JdbcOrderRepositoryTest {

    private final OrderTestFixture fx = new OrderTestFixture();
    private final JdbcOrderRepository orders = fx.orders;

    @AfterEach
    void tearDown() {
        fx.close();
    }

    private static Money money(String amount) {
        return Money.of(new BigDecimal(amount));
    }

    private static String orderNumber() {
        return "MC-ORD-20260301-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    /** A checked-out cart row to satisfy the order's foreign key. */
    private UUID checkedOutCart(UUID customer) {
        Cart cart = new Cart(UUID.randomUUID(), customer, CartStatus.CHECKED_OUT, List.of(), LocalDateTime.now(),
                LocalDateTime.now());
        fx.base.carts.save(cart);
        return cart.getId();
    }

    private Order newOrder(UUID customer, String key) {
        UUID latte = fx.menuItem("Latte " + UUID.randomUUID(), "4.25");
        return new Order(orderNumber(), customer, checkedOutCart(customer), key,
                List.of(OrderItem.of(1, latte, "Latte", money("4.25"), 2)));
    }

    @Test
    void orderWithLinesRoundTripsAndOnlyThePaymentStatusChanges() {
        UUID customer = fx.customer();
        UUID muffin = fx.menuItem("Muffin", "3.50");
        Order order = newOrder(customer, "key-1");
        Order twoLines = new Order(order.getOrderNumber(), customer, order.getCartId(), "key-1",
                List.of(order.getItems().get(0), OrderItem.of(2, muffin, "Muffin", money("3.50"), 1)));
        orders.save(twoLines);

        Order loaded = orders.findById(twoLines.getId()).orElseThrow();
        assertNotSame(twoLines, loaded);
        assertEquals(twoLines.getOrderNumber(), loaded.getOrderNumber());
        assertEquals(customer, loaded.getCustomerId());
        assertEquals("key-1", loaded.getIdempotencyKey());
        assertEquals(List.of("Latte", "Muffin"), loaded.getItems().stream().map(OrderItem::getName).toList());
        assertEquals("4.25", loaded.getItems().get(0).getUnitPrice().getAmount().toPlainString());
        assertEquals(money("12.00"), loaded.getTotal());
        assertEquals(OrderStatus.AWAITING_PAYMENT, loaded.getStatus());
        assertEquals(twoLines.getCreatedAt(), loaded.getPlacedAt());

        UUID paymentId = fx.paymentService.processCardPayment(
                new PaymentRequest(loaded.getId(), PayableType.ORDER, loaded.getTotal(), "x"), "tok_visa").getPaymentId();
        loaded.markPaid(paymentId, LocalDateTime.now());
        orders.save(loaded);
        Order paid = orders.findByCustomerAndIdempotencyKey(customer, "key-1").orElseThrow();
        assertEquals(OrderStatus.PAID, paid.getStatus());
        assertEquals(paymentId, paid.getPaymentId());
        assertEquals(2, paid.getItems().size(), "lines never change");
    }

    @Test
    void idempotencyKeysAreUniquePerCustomerAndAnOrderIsPlacedOncePerCart() {
        UUID ann = fx.customer();
        orders.save(newOrder(ann, "same-key"));
        OrderConflictException duplicate = assertThrows(OrderConflictException.class,
                () -> orders.save(newOrder(ann, "same-key")));
        assertTrue(duplicate.getMessage().contains("Idempotency-Key"));
        orders.save(newOrder(fx.customer(), "same-key"));                    // another customer may use the same key

        Order first = newOrder(ann, "key-a");
        orders.save(first);
        Order sameCart = new Order(orderNumber(), ann, first.getCartId(), "key-b", first.getItems());
        assertThrows(OrderConflictException.class, () -> orders.save(sameCart), "one order per cart");
        assertEquals(3, orders.findAll().size());
    }

    @Test
    void aPaidOrderIsNeverChangedBackByAStaleCopy() {
        UUID customer = fx.customer();
        Order order = newOrder(customer, "key-1");
        orders.save(order);
        Order stale = orders.findById(order.getId()).orElseThrow();
        Order current = orders.findById(order.getId()).orElseThrow();
        UUID paymentId = fx.paymentService.processCardPayment(
                new PaymentRequest(order.getId(), PayableType.ORDER, order.getTotal(), "x"), "tok_visa").getPaymentId();
        current.markPaid(paymentId, LocalDateTime.now());
        orders.save(current);

        stale.markPaymentPending();
        assertThrows(OrderConflictException.class, () -> orders.save(stale));
        assertEquals(OrderStatus.PAID, orders.findById(order.getId()).orElseThrow().getStatus());
    }

    @Test
    void theDatabaseRejectsInconsistentRows() throws SQLException {
        UUID customer = fx.customer();
        Order order = newOrder(customer, "key-1");
        orders.save(order);
        try (Connection connection = fx.base.db.rawConnection()) {
            try (PreparedStatement ps = connection.prepareStatement("INSERT INTO ORDER_ITEMS (ORDER_ID, LINE_NUMBER, "
                    + "MENU_ITEM_ID, ITEM_NAME, UNIT_PRICE, QUANTITY, LINE_TOTAL) VALUES (?, 2, ?, 'X', 2.00, 3, 5.00)")) {
                ps.setObject(1, order.getId());
                ps.setObject(2, order.getItems().get(0).getMenuItemId());
                assertThrows(SQLException.class, ps::executeUpdate, "line total must be price x quantity");
            }
            try (PreparedStatement ps = connection.prepareStatement("UPDATE ORDERS SET STATUS = 'PAID' WHERE ID = ?")) {
                ps.setObject(1, order.getId());
                assertThrows(SQLException.class, ps::executeUpdate, "PAID needs a payment");
            }
            try (PreparedStatement ps = connection.prepareStatement("UPDATE ORDERS SET TOTAL = 1.00 WHERE ID = ?")) {
                ps.setObject(1, order.getId());
                assertThrows(SQLException.class, ps::executeUpdate, "total = subtotal");
            }
        }
    }

    @Test
    void ordersAreListedNewestFirstAndFindByIdLocks() throws Exception {
        UUID customer = fx.customer();
        Order older = newOrder(customer, "k1");
        orders.save(older);
        Thread.sleep(5);
        Order newer = newOrder(customer, "k2");
        orders.save(newer);
        orders.save(newOrder(fx.customer(), "k3"));
        assertEquals(List.of(newer.getId(), older.getId()),
                orders.findByCustomer(customer).stream().map(Order::getId).toList());

        Transaction holder = fx.base.db.transactionManager().begin();
        orders.findById(older.getId()).orElseThrow();
        CompletableFuture<Void> competitor = CompletableFuture.runAsync(() -> {
            Transaction tx = fx.base.db.transactionManager().begin();
            Order o = orders.findById(older.getId()).orElseThrow();            // waits for the holder
            o.markPaymentPending();
            orders.save(o);
            fx.base.db.transactionManager().commit(tx);
        });
        assertThrows(TimeoutException.class, () -> competitor.get(500, TimeUnit.MILLISECONDS));
        fx.base.db.transactionManager().commit(holder);
        competitor.get(10, TimeUnit.SECONDS);
        assertEquals(OrderStatus.PAYMENT_PENDING, orders.findById(older.getId()).orElseThrow().getStatus());
    }
}

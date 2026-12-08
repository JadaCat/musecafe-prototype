package com.musecafe.order.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.cart.service.CartView;
import com.musecafe.cart.service.EmptyCartException;
import com.musecafe.common.Money;
import com.musecafe.common.NotFoundException;
import com.musecafe.common.PayableType;
import com.musecafe.common.ValidationException;
import com.musecafe.middleware.payment.CardTokens;
import com.musecafe.order.OrderTestFixture;
import com.musecafe.order.model.Order;
import com.musecafe.order.model.OrderStatus;
import com.musecafe.order.repository.OrderRepository;
import com.musecafe.payment.model.PaymentStatus;
import com.musecafe.payment.service.PaymentRequest;
import com.musecafe.payment.service.PaymentResult;
import com.musecafe.payment.service.PaymentService;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Checkout and orders on the real account, menu, cart, payment and order modules and one private database. */
class OrderServicePersistenceTest {

    private final OrderTestFixture fx = new OrderTestFixture();
    private final OrderService orders = fx.orderService;
    private final UUID customer = fx.customer();
    private final UUID latte = fx.menuItem("Latte", "4.25");
    private final UUID muffin = fx.menuItem("Muffin", "3.50");

    @AfterEach
    void tearDown() {
        fx.close();
    }

    /** Stands in for the process dying at that point: nothing after it runs, and nothing catches it. */
    @SuppressWarnings("serial")
    static final class SimulatedCrash extends RuntimeException {
        SimulatedCrash(String where) {
            super("simulated crash " + where);
        }
    }

    private static Money money(String amount) {
        return Money.of(new BigDecimal(amount));
    }

    private void fillCart() {
        fx.base.cartService.addItem(customer, latte, 2);
        fx.base.cartService.addItem(customer, muffin, 1);
    }

    /** A PaymentService that delegates, except where the handler intercepts processCardPayment. */
    private PaymentService paymentServiceIntercepting(java.util.function.Function<Object[], Object> processCardPayment) {
        return (PaymentService) Proxy.newProxyInstance(PaymentService.class.getClassLoader(),
                new Class<?>[] {PaymentService.class}, (proxy, method, args) -> {
                    if (method.getName().equals("processCardPayment")) {
                        return processCardPayment.apply(args);
                    }
                    try {
                        return method.invoke(fx.paymentService, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    @Test
    void successfulCheckoutPaysCopiesTheCartAndIssuesAReceipt() throws SQLException {
        fillCart();
        OrderView order = orders.checkout(customer, "checkout-1", "tok_visa");

        assertEquals(OrderStatus.PAID, order.status());
        assertTrue(order.orderNumber().matches("MC-ORD-\\d{8}-[0-9A-F]{8}"), order.orderNumber());
        assertEquals(List.of("Latte", "Muffin"), order.items().stream().map(OrderView.Line::name).toList());
        assertEquals(money("4.25"), order.items().get(0).unitPrice());
        assertEquals(2, order.items().get(0).quantity());
        assertEquals(money("8.50"), order.items().get(0).lineTotal());
        assertEquals(money("12.00"), order.subtotal());
        assertEquals(money("12.00"), order.total());
        assertNotNull(order.paidAt());
        assertEquals(PaymentStatus.COMPLETED, order.payment().status());
        assertTrue(order.payment().receiptNumber().matches("MC-\\d{8}-[0-9A-F]{8}"));
        assertFalse(order.canRetryPayment());

        CartView cart = fx.base.cartService.getCart(customer);
        assertNull(cart.cartId(), "the cart was checked out; the customer starts with a new one");
        assertEquals(1, fx.count("ORDERS"));
        assertEquals(1, fx.count("PAYMENTS"));
        assertEquals(List.of(false), fx.processor.transactionActiveDuringCall, "processor never called in a transaction");
        assertEquals(money("12.00"), fx.paymentService.getPaymentResult(order.payment().paymentId()).getAmount());
        assertFalse(fx.base.db.transactionManager().isTransactionActive());
    }

    @Test
    void aDeclinedPaymentCanBeRetriedAndTheOrderIsThenPaid() {
        fillCart();
        OrderView declined = orders.checkout(customer, "checkout-1", CardTokens.DECLINE);
        assertEquals(OrderStatus.AWAITING_PAYMENT, declined.status());
        assertEquals(PaymentStatus.FAILED, declined.payment().status());
        assertTrue(declined.canRetryPayment());

        OrderView replay = orders.checkout(customer, "checkout-1", "tok_visa");
        assertEquals(declined.orderId(), replay.orderId());
        assertEquals(PaymentStatus.FAILED, replay.payment().status(), "a replay never retries a declined payment");
        assertEquals(1, fx.processor.tokens.size());

        OrderView paid = orders.retryPayment(customer, declined.orderId(), "tok_visa");
        assertEquals(OrderStatus.PAID, paid.status());
        assertEquals(PaymentStatus.COMPLETED, paid.payment().status());
        assertNotNull(paid.payment().receiptNumber());
        assertEquals(2, fx.paymentService.getPaymentHistory(paid.orderId(), PayableType.ORDER).size());
    }

    @Test
    void anUnknownOutcomeIsPendingIsNeverRetriedAutomaticallyAndIsReconciledOnceResolved() {
        fillCart();
        OrderView pending = orders.checkout(customer, "checkout-1", CardTokens.ERROR);
        assertEquals(OrderStatus.PAYMENT_PENDING, pending.status());
        assertEquals(PaymentStatus.PENDING, pending.payment().status());
        assertFalse(pending.canRetryPayment());

        assertThrows(IllegalStateException.class, () -> orders.retryPayment(customer, pending.orderId(), "tok_visa"),
                "a pending payment must be resolved first");
        assertEquals(PaymentStatus.PENDING, orders.checkout(customer, "checkout-1", "tok_visa").payment().status(),
                "a replay does not retry it either");
        assertEquals(1, fx.processor.tokens.size());

        fx.paymentService.resolvePendingCardPayment(pending.payment().paymentId(), true, "STUB-AUTH-M", UUID.randomUUID());
        OrderView resolved = orders.getOrder(customer, pending.orderId());
        assertEquals(OrderStatus.PAID, resolved.status(), "the order follows its payment");
        assertNotNull(resolved.payment().receiptNumber());
    }

    @Test
    void aPendingPaymentResolvedAsDeclinedAllowsARetry() {
        fillCart();
        OrderView pending = orders.checkout(customer, "checkout-1", CardTokens.ERROR);
        fx.paymentService.resolvePendingCardPayment(pending.payment().paymentId(), false, null, UUID.randomUUID());
        OrderView afterResolution = orders.getOrder(customer, pending.orderId());
        assertEquals(OrderStatus.AWAITING_PAYMENT, afterResolution.status());
        assertTrue(afterResolution.canRetryPayment());
        assertEquals(OrderStatus.PAID, orders.retryPayment(customer, pending.orderId(), "tok_visa").status());
    }

    @Test
    void anEmptyCartCannotBeCheckedOut() throws SQLException {
        assertThrows(EmptyCartException.class, () -> orders.checkout(customer, "k1", "tok_visa"), "no cart at all");
        fx.base.cartService.addItem(customer, latte, 1);
        fx.base.cartService.clear(customer);
        assertThrows(EmptyCartException.class, () -> orders.checkout(customer, "k2", "tok_visa"), "an emptied cart");
        assertEquals(0, fx.count("ORDERS"));
        assertTrue(fx.processor.tokens.isEmpty());
    }

    @Test
    void anUnavailableItemBlocksCheckoutAndChangesNothing() throws SQLException {
        fillCart();
        fx.base.menu.setAvailability(muffin, false, null);
        ItemsUnavailableException e = assertThrows(ItemsUnavailableException.class,
                () -> orders.checkout(customer, "k1", "tok_visa"));
        assertEquals(List.of("Muffin"), e.getItemNames());
        assertEquals(0, fx.count("ORDERS"));
        assertEquals(0, fx.count("PAYMENTS"));
        assertTrue(fx.processor.tokens.isEmpty());
        CartView cart = fx.base.cartService.getCart(customer);
        assertNotNull(cart.cartId(), "the cart stays open with its contents");
        assertEquals(3, cart.itemCount());

        fx.base.cartService.removeItem(customer, muffin);
        assertEquals(OrderStatus.PAID, orders.checkout(customer, "k1", "tok_visa").status(), "then checkout works");
    }

    @Test
    void placedOrdersKeepTheirHistoricalPrices() {
        fillCart();
        OrderView placed = orders.checkout(customer, "k1", "tok_visa");
        fx.base.menu.updatePrice(latte, money("9.99"), null);
        fx.base.menu.retireMenuItem(muffin, null);

        OrderView later = orders.getOrder(customer, placed.orderId());
        assertEquals(money("4.25"), later.items().get(0).unitPrice());
        assertEquals(money("12.00"), later.total());
        assertEquals(placed.items(), later.items());
        assertEquals(money("12.00"), fx.paymentService.getPaymentResult(later.payment().paymentId()).getAmount());
    }

    @Test
    void repeatingACheckoutKeyReturnsTheSameOrderAndNeverChargesTwice() throws SQLException {
        fillCart();
        OrderView first = orders.checkout(customer, "same-key", "tok_visa");
        fx.base.cartService.addItem(customer, latte, 5);                       // a new cart after checkout
        OrderView again = orders.checkout(customer, "same-key", "tok_visa");

        assertEquals(first.orderId(), again.orderId());
        assertEquals(first.items(), again.items(), "the repeat ignores the new cart");
        assertEquals(1, fx.count("ORDERS"));
        assertEquals(1, fx.count("PAYMENTS"));
        assertEquals(1, fx.processor.tokens.size());
        assertEquals(5, fx.base.cartService.getCart(customer).itemCount(), "the new cart is untouched");
        assertEquals(OrderStatus.PAID, orders.checkout(customer, "new-key", "tok_visa").status(), "a new key: new order");
    }

    @Test
    void invalidKeysAndCardNumbersAreRejectedBeforeAnythingIsWritten() throws SQLException {
        fillCart();
        assertThrows(ValidationException.class, () -> orders.checkout(customer, null, "tok_visa"));
        assertThrows(ValidationException.class, () -> orders.checkout(customer, " ", "tok_visa"));
        assertThrows(ValidationException.class, () -> orders.checkout(customer, "has spaces", "tok_visa"));
        assertThrows(ValidationException.class, () -> orders.checkout(customer, "k".repeat(101), "tok_visa"));
        assertThrows(ValidationException.class, () -> orders.checkout(customer, "k1", "4111 1111 1111 1111"));
        assertThrows(ValidationException.class, () -> orders.checkout(customer, "k1", null));
        assertEquals(0, fx.count("ORDERS"));
        assertEquals(3, fx.base.cartService.getCart(customer).itemCount(), "the cart is untouched");
    }

    @Test
    void anInterruptionAfterTheOrderCommitIsRecoveredByRepeatingTheCheckout() throws SQLException {
        fillCart();
        OrderService crashing = fx.orderService(paymentServiceIntercepting(args -> {
            throw new SimulatedCrash("before the payment started");
        }), fx.orders);
        assertThrows(SimulatedCrash.class, () -> crashing.checkout(customer, "k1", "tok_visa"));
        Order committed = fx.orders.findByCustomerAndIdempotencyKey(customer, "k1").orElseThrow();
        assertEquals(OrderStatus.AWAITING_PAYMENT, committed.getStatus(), "the order was committed");
        assertEquals(0, fx.count("PAYMENTS"), "but no payment was ever started");
        assertTrue(fx.processor.tokens.isEmpty());

        OrderView recovered = orders.checkout(customer, "k1", "tok_visa");     // the client simply repeats
        assertEquals(committed.getId(), recovered.orderId());
        assertEquals(OrderStatus.PAID, recovered.status());
        assertEquals(1, fx.processor.tokens.size());
        assertEquals(1, fx.count("ORDERS"));
    }

    @Test
    void anInterruptionAfterThePaymentIsRepairedFromThePaymentRecord() throws SQLException {
        fillCart();
        OrderService crashingAfterPayment = fx.orderService(paymentServiceIntercepting(args -> {
            fx.paymentService.processCardPayment((PaymentRequest) args[0], (String) args[1]);
            throw new SimulatedCrash("after the payment, before the order was updated");
        }), fx.orders);
        assertThrows(SimulatedCrash.class, () -> crashingAfterPayment.checkout(customer, "k1", "tok_visa"));
        Order stored = fx.orders.findByCustomerAndIdempotencyKey(customer, "k1").orElseThrow();
        assertEquals(OrderStatus.AWAITING_PAYMENT, stored.getStatus(), "the order row was not updated");

        assertEquals(OrderStatus.PAID, orders.getOrder(customer, stored.getId()).status(), "reconciled on read");
        assertEquals(OrderStatus.PAID, orders.checkout(customer, "k1", "tok_visa").status());
        assertEquals(1, fx.processor.tokens.size(), "never charged again");
        assertEquals(1, fx.count("PAYMENTS"));
    }

    @Test
    void aPaidOrderCanNeverBeChargedAgain() throws SQLException {
        fillCart();
        OrderView paid = orders.checkout(customer, "k1", "tok_visa");
        assertThrows(IllegalStateException.class, () -> orders.retryPayment(customer, paid.orderId(), "tok_visa"));
        orders.checkout(customer, "k1", "tok_visa");
        assertThrows(IllegalStateException.class, () -> fx.paymentService.processCardPayment(
                new PaymentRequest(paid.orderId(), PayableType.ORDER, paid.total(), "direct"), "tok_visa"),
                "the payment module refuses too");
        assertEquals(1, fx.processor.tokens.size());
        assertEquals(1, fx.count("PAYMENTS"));
    }

    @Test
    void customersCanOnlySeeAndPayTheirOwnOrders() {
        fillCart();
        OrderView annsOrder = orders.checkout(customer, "k1", CardTokens.DECLINE);
        UUID bob = fx.customer();

        assertThrows(NotFoundException.class, () -> orders.getOrder(bob, annsOrder.orderId()));
        assertThrows(NotFoundException.class, () -> orders.retryPayment(bob, annsOrder.orderId(), "tok_visa"));
        assertThrows(NotFoundException.class, () -> orders.getOrder(customer, UUID.randomUUID()));
        assertTrue(orders.listOrders(bob).isEmpty());
        assertEquals(List.of(annsOrder.orderId()), orders.listOrders(customer).stream().map(OrderView::orderId).toList());
        assertEquals(1, fx.processor.tokens.size(), "Bob's attempt never reached the processor");
    }

    @Test
    void aFailureInsideTheOrderTransactionRollsEverythingBack() throws SQLException {
        fillCart();
        AtomicBoolean fail = new AtomicBoolean(true);
        OrderRepository failingAfterSave = (OrderRepository) Proxy.newProxyInstance(OrderRepository.class.getClassLoader(),
                new Class<?>[] {OrderRepository.class}, (proxy, method, args) -> {
                    Object result;
                    try {
                        result = method.invoke(fx.orders, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                    if (method.getName().equals("save") && fail.getAndSet(false)) {
                        throw new IllegalStateException("simulated failure after the order rows were written");
                    }
                    return result;
                });
        OrderService failing = fx.orderService(fx.paymentService, failingAfterSave);

        assertThrows(IllegalStateException.class, () -> failing.checkout(customer, "k1", "tok_visa"));
        assertEquals(0, fx.count("ORDERS"), "order rolled back");
        assertEquals(0, fx.count("ORDER_ITEMS"));
        assertEquals(0, fx.count("PAYMENTS"));
        assertEquals(3, fx.base.cartService.getCart(customer).itemCount(), "the cart is open again, unchanged");
        assertFalse(fx.base.db.transactionManager().isTransactionActive());

        assertEquals(OrderStatus.PAID, failing.checkout(customer, "k1", "tok_visa").status(), "and checkout then works");
        assertEquals(1, fx.count("ORDERS"));
    }

    @Test
    void ordersAreListedNewestFirstWithTheirPayments() throws Exception {
        fillCart();
        OrderView first = orders.checkout(customer, "k1", "tok_visa");
        Thread.sleep(5);
        fx.base.cartService.addItem(customer, latte, 1);
        OrderView second = orders.checkout(customer, "k2", CardTokens.DECLINE);
        List<OrderView> list = orders.listOrders(customer);
        assertEquals(List.of(second.orderId(), first.orderId()), list.stream().map(OrderView::orderId).toList());
        assertEquals(List.of(OrderStatus.AWAITING_PAYMENT, OrderStatus.PAID), list.stream().map(OrderView::status).toList());
        PaymentResult latest = fx.paymentService.getPaymentHistory(second.orderId(), PayableType.ORDER).get(0);
        assertEquals(latest.getPaymentId(), list.get(0).payment().paymentId());
        assertEquals(List.of(second.orderId()),
                orders.listRecentOrders(customer, 1).stream().map(OrderView::orderId).toList(), "the newest only");
        assertThrows(ValidationException.class, () -> orders.listRecentOrders(customer, 0));
    }
}

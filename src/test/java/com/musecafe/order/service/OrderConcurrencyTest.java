package com.musecafe.order.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.cart.service.EmptyCartException;
import com.musecafe.common.PayableType;
import com.musecafe.middleware.payment.CardTokens;
import com.musecafe.order.OrderTestFixture;
import com.musecafe.order.model.Order;
import com.musecafe.order.model.OrderItem;
import com.musecafe.order.model.OrderStatus;
import com.musecafe.order.repository.OrderRepository;
import com.musecafe.payment.service.PaymentService;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Checkout under real concurrency (each request on its own thread and transaction, one database), including how the
 * P3 cart lock and the P4 one-active-payment rule work together: no duplicate orders, no duplicate payments, no lost
 * cart changes.
 */
class OrderConcurrencyTest {

    private final OrderTestFixture fx = new OrderTestFixture();
    private final UUID customer = fx.customer();
    private final UUID latte = fx.menuItem("Latte", "4.25");
    private final UUID muffin = fx.menuItem("Muffin", "3.50");
    private final ExecutorService pool = Executors.newFixedThreadPool(4);

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
        fx.close();
    }

    /** Wraps {@code target}; the first two calls of {@code method} wait at a barrier before returning. */
    @SuppressWarnings("unchecked")
    private <T> T holdingFirstTwoCalls(Class<T> type, T target, String method) {
        CyclicBarrier barrier = new CyclicBarrier(2);
        AtomicInteger calls = new AtomicInteger();
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, m, args) -> {
            boolean hold = m.getName().equals(method) && calls.incrementAndGet() <= 2;
            if (hold && method.startsWith("process")) {
                barrier.await(10, TimeUnit.SECONDS);       // both racers arrive before either proceeds
            }
            Object result;
            try {
                result = m.invoke(target, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
            if (hold && !method.startsWith("process")) {
                barrier.await(10, TimeUnit.SECONDS);       // both racers have seen the result before either proceeds
            }
            return result;
        });
    }

    private List<Object> race(Callable<?> first, Callable<?> second) throws Exception {
        List<Future<?>> futures = List.of(pool.submit(first), pool.submit(second));
        List<Object> outcomes = new ArrayList<>();
        for (Future<?> future : futures) {
            try {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            } catch (ExecutionException e) {
                outcomes.add(e.getCause());
            }
        }
        return outcomes;
    }

    private void fillCart() {
        fx.base.cartService.addItem(customer, latte, 2);
        fx.base.cartService.addItem(customer, muffin, 1);
    }

    @Test
    void twoSimultaneousCheckoutsWithTheSameKeyCreateOneOrderAndOnePayment() throws Exception {
        fillCart();
        // Both requests look up the key and find nothing before either places the order.
        OrderRepository racing = holdingFirstTwoCalls(OrderRepository.class, fx.orders, "findByCustomerAndIdempotencyKey");
        OrderService service = fx.orderService(fx.paymentService, racing);

        List<Object> outcomes = race(() -> service.checkout(customer, "double-click", "tok_visa"),
                () -> service.checkout(customer, "double-click", "tok_visa"));

        assertEquals(1, fx.count("ORDERS"), "one order: " + outcomes);
        assertEquals(1, fx.count("PAYMENTS"), "one payment");
        assertEquals(1, fx.processor.tokens.size(), "one processor call");
        UUID orderId = fx.orders.findByCustomerAndIdempotencyKey(customer, "double-click").orElseThrow().getId();
        for (Object outcome : outcomes) {
            if (outcome instanceof OrderView view) {
                assertEquals(orderId, view.orderId(), "both answers name the same order");
            } else {
                // The loser may arrive while the winner's payment is in flight; it is told exactly that and charges
                // nothing. It must never be told the cart is empty: its order exists.
                IllegalStateException inProgress = assertInstanceOf(IllegalStateException.class, outcome);
                assertTrue(!(outcome instanceof EmptyCartException)
                        && inProgress.getMessage().contains("already in progress"), "unexpected: " + outcome);
            }
        }
        assertEquals(OrderStatus.PAID, fx.orderService.getOrder(customer, orderId).status());
    }

    /**
     * Regression (found while verifying P5): a duplicate checkout that decided to pay (no attempt yet) but reached the
     * payment module only after the other request had paid was refused by the payment service's own check, and the
     * duplicate request failed instead of returning the paid order. Nothing was ever charged twice.
     */
    @Test
    void aDuplicateCheckoutThatReachesThePaymentAfterTheOrderWasPaidReturnsThePaidOrder() throws Exception {
        fillCart();
        java.util.concurrent.CountDownLatch held = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        Thread[] heldThread = new Thread[1];
        PaymentService holding = (PaymentService) Proxy.newProxyInstance(PaymentService.class.getClassLoader(),
                new Class<?>[] {PaymentService.class}, (proxy, m, args) -> {
                    if (m.getName().equals("processCardPayment") && Thread.currentThread() == heldThread[0]) {
                        held.countDown();
                        assertTrue(release.await(10, TimeUnit.SECONDS));
                    }
                    try {
                        return m.invoke(fx.paymentService, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        OrderService service = fx.orderService(holding, fx.orders);

        Future<OrderView> late = pool.submit(() -> {
            heldThread[0] = Thread.currentThread();         // places the order, then is held just before paying
            return service.checkout(customer, "dup", "tok_visa");
        });
        assertTrue(held.await(10, TimeUnit.SECONDS));
        OrderView first = service.checkout(customer, "dup", "tok_visa");   // the duplicate pays the order
        assertEquals(OrderStatus.PAID, first.status());
        release.countDown();

        OrderView lateResult = late.get(30, TimeUnit.SECONDS);
        assertEquals(first.orderId(), lateResult.orderId());
        assertEquals(OrderStatus.PAID, lateResult.status(), "the late request returns the paid order");
        assertEquals(1, fx.processor.tokens.size());
        assertEquals(1, fx.count("PAYMENTS"));
    }

    /**
     * Regression (found while running the P6 suite): a payment attempt refused because another attempt was pending
     * checked "paid?" before "still open?"; when the other attempt completed between the two reads, neither matched
     * and the raw refusal was returned instead of the paid order. Deterministic: the concurrent attempt is completed
     * exactly in that window.
     */
    @Test
    void aRefusedPaymentWhoseCompetitorCompletesMeanwhileReturnsThePaidOrder() throws Exception {
        fillCart();
        OrderView declined = fx.orderService.checkout(customer, "k1", CardTokens.DECLINE);
        java.util.concurrent.atomic.AtomicBoolean competitorPending = new java.util.concurrent.atomic.AtomicBoolean();
        UUID[] competitor = new UUID[1];
        PaymentService racing = (PaymentService) Proxy.newProxyInstance(PaymentService.class.getClassLoader(),
                new Class<?>[] {PaymentService.class}, (proxy, m, args) -> {
                    if (m.getName().equals("processCardPayment")) {
                        // Another request's attempt is in flight (outcome not yet known) ...
                        competitor[0] = fx.paymentService.processCardPayment(
                                (com.musecafe.payment.service.PaymentRequest) args[0], CardTokens.ERROR).getPaymentId();
                        competitorPending.set(true);
                    } else if (m.getName().equals("findOpenPayment") && competitorPending.getAndSet(false)) {
                        // ... and completes right after this request was refused.
                        fx.paymentService.resolvePendingCardPayment(competitor[0], true, "STUB-AUTH-W", UUID.randomUUID());
                    }
                    try {
                        return m.invoke(fx.paymentService, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });

        OrderView result = fx.orderService(racing, fx.orders).retryPayment(customer, declined.orderId(), "tok_visa");

        assertEquals(OrderStatus.PAID, result.status(), "the paid order is returned");
        assertEquals(competitor[0], result.payment().paymentId());
        assertEquals(java.util.List.of(CardTokens.DECLINE, CardTokens.ERROR), fx.processor.tokens,
                "this request never reached the processor");
    }

    @Test
    void twoSimultaneousCheckoutsWithDifferentKeysCreateOneOrderFromTheCart() throws Exception {
        fillCart();
        List<Object> outcomes = race(() -> fx.orderService.checkout(customer, "key-a", "tok_visa"),
                () -> fx.orderService.checkout(customer, "key-b", "tok_visa"));

        assertEquals(1, outcomes.stream().filter(o -> o instanceof OrderView).count(), "one checkout wins: " + outcomes);
        assertInstanceOf(EmptyCartException.class,
                outcomes.stream().filter(o -> o instanceof Throwable).findFirst().orElseThrow(),
                "the other waited on the cart lock and found it already checked out");
        assertEquals(1, fx.count("ORDERS"));
        assertEquals(1, fx.count("PAYMENTS"));
    }

    @Test
    void cartChangesDuringCheckoutAreNeverLost() throws Exception {
        fx.base.cartService.addItem(customer, latte, 1);
        int additions = 30;
        Future<?> adder = pool.submit(() -> {
            for (int i = 0; i < additions; i++) {
                fx.base.cartService.addItem(customer, muffin, 1);
            }
            return null;
        });
        Future<OrderView> checkout = pool.submit(() -> {
            Thread.sleep(20);
            return fx.orderService.checkout(customer, "mid-flight", "tok_visa");
        });
        adder.get(30, TimeUnit.SECONDS);
        OrderView order = checkout.get(30, TimeUnit.SECONDS);

        int inOrder = order.items().stream().filter(l -> l.menuItemId().equals(muffin)).mapToInt(OrderView.Line::quantity).sum();
        int inNewCart = fx.base.cartService.getCart(customer).items().stream()
                .filter(l -> l.menuItemId().equals(muffin)).mapToInt(l -> l.quantity()).sum();
        assertEquals(additions, inOrder + inNewCart,
                "every addition is either in the order or in the new cart (P3 lock): " + inOrder + " + " + inNewCart);
        Order stored = fx.orders.findById(order.orderId()).orElseThrow();
        assertEquals(stored.getTotal(), stored.getItems().stream().map(OrderItem::getLineTotal)
                .reduce(com.musecafe.common.Money.zero(), com.musecafe.common.Money::add));
    }

    @Test
    void twoSimultaneousPaymentRetriesChargeAtMostOnce() throws Exception {
        fillCart();
        OrderView declined = fx.orderService.checkout(customer, "k1", CardTokens.DECLINE);
        // Both retries pass the order's own checks, then race into the payment module.
        PaymentService racing = holdingFirstTwoCalls(PaymentService.class, fx.paymentService, "processCardPayment");
        OrderService service = fx.orderService(racing, fx.orders);

        List<Object> outcomes = race(() -> service.retryPayment(customer, declined.orderId(), "tok_visa"),
                () -> service.retryPayment(customer, declined.orderId(), "tok_visa"));

        assertEquals(2, fx.processor.tokens.size(), "the decline plus exactly one retry reached the processor: " + outcomes);
        assertEquals(2, fx.paymentService.getPaymentHistory(declined.orderId(), PayableType.ORDER).size());
        assertTrue(outcomes.stream().anyMatch(o -> o instanceof OrderView v && v.status() == OrderStatus.PAID));
        assertTrue(outcomes.stream().allMatch(o -> o instanceof OrderView || o instanceof IllegalStateException),
                "the other retry is told a payment is in progress (P4 one-active-payment rule): " + outcomes);
        assertEquals(OrderStatus.PAID, fx.orderService.getOrder(customer, declined.orderId()).status());
    }

    @Test
    void manyConcurrentCheckoutRepeatsNeverDuplicateAnything() throws Exception {
        fillCart();
        List<Callable<Object>> tasks = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            tasks.add(() -> {
                try {
                    return fx.orderService.checkout(customer, "storm", "tok_visa");
                } catch (IllegalStateException inProgress) {
                    return inProgress;
                }
            });
        }
        for (Future<Object> f : pool.invokeAll(tasks, 60, TimeUnit.SECONDS)) {
            f.get();
        }
        assertEquals(1, fx.count("ORDERS"));
        assertEquals(1, fx.count("PAYMENTS"));
        assertEquals(1, fx.processor.tokens.size());
        assertEquals(OrderStatus.PAID, fx.orderService.listOrders(customer).get(0).status());
    }
}

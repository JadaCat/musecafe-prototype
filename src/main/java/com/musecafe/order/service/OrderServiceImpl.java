package com.musecafe.order.service;

import com.musecafe.cart.model.CartItem;
import com.musecafe.cart.service.CartService;
import com.musecafe.cart.service.CheckedOutCart;
import com.musecafe.cart.service.EmptyCartException;
import com.musecafe.common.NotFoundException;
import com.musecafe.common.PayableType;
import com.musecafe.common.ValidationException;
import com.musecafe.menu.service.MenuItemSummary;
import com.musecafe.menu.service.MenuService;
import com.musecafe.middleware.payment.CardTokens;
import com.musecafe.middleware.transaction.Transaction;
import com.musecafe.middleware.transaction.TransactionManager;
import com.musecafe.order.model.Order;
import com.musecafe.order.model.OrderItem;
import com.musecafe.order.repository.OrderConflictException;
import com.musecafe.order.repository.OrderRepository;
import com.musecafe.payment.model.PaymentStatus;
import com.musecafe.payment.service.PaymentRequest;
import com.musecafe.payment.service.PaymentResult;
import com.musecafe.payment.service.PaymentService;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Checkout and orders (Milestone 2 P5).
 * <p>
 * <b>Checkout.</b> (1) Validate the idempotency key and card token, before anything is written. (2) If an order
 * already exists for (customer, key), use it. Otherwise (3) <em>order transaction</em>: lock and check out the open cart
 * (P3 lock), lock the menu items in id order and re-check that each is orderable, copy names and current prices into
 * a new AWAITING_PAYMENT order, mark the cart CHECKED_OUT, commit. (4) With no transaction open, pay with
 * {@link PaymentService#processCardPayment}, which itself refuses to run inside a transaction and keeps the processor
 * call outside its own two transactions. (5) Record the outcome on the order.
 * <p>
 * <b>Payments are the source of truth.</b> The order's status is reconciled from its payments (successful → PAID,
 * pending → PAYMENT_PENDING, otherwise AWAITING_PAYMENT) before every payment decision and on every read, so an
 * interruption between any two steps is repaired the next time the order is touched. The database allows only one
 * active (pending or successful) payment per order (P4), so concurrent requests can never charge an order twice.
 * <p>
 * <b>Idempotency and recovery.</b> A repeated checkout with the same key returns the same order. It starts a payment
 * only if the order has never had a payment attempt, which is exactly the "committed, but payment never started"
 * case; it never retries a declined attempt (that is {@link #retryPayment}) and never retries an attempt whose outcome
 * is unknown (that must be resolved first).
 */
public class OrderServiceImpl implements OrderService {

    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9._:-]{1,100}");
    private static final DateTimeFormatter ORDER_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final OrderRepository orderRepository;
    private final CartService cartService;
    private final MenuService menuService;
    private final PaymentService paymentService;
    private final TransactionManager transactionManager;

    public OrderServiceImpl(OrderRepository orderRepository, CartService cartService, MenuService menuService,
                            PaymentService paymentService, TransactionManager transactionManager) {
        this.orderRepository = Objects.requireNonNull(orderRepository, "orderRepository");
        this.cartService = Objects.requireNonNull(cartService, "cartService");
        this.menuService = Objects.requireNonNull(menuService, "menuService");
        this.paymentService = Objects.requireNonNull(paymentService, "paymentService");
        this.transactionManager = Objects.requireNonNull(transactionManager, "transactionManager");
    }

    // ------------------------------------------------------------------ checkout and payment

    @Override
    public OrderView checkout(UUID customerId, String idempotencyKey, String cardToken) {
        Objects.requireNonNull(customerId, "customerId");
        requireIdempotencyKey(idempotencyKey);
        CardTokens.requireToken(cardToken);                // never a card number; nothing is written for one
        requireNoActiveTransaction("checkout");

        Order order = orderRepository.findByCustomerAndIdempotencyKey(customerId, idempotencyKey)
                .orElseGet(() -> placeOrder(customerId, idempotencyKey));
        order = reconcile(order.getId());
        if (!order.isPaid() && paymentService.getPaymentHistory(order.getId(), PayableType.ORDER).isEmpty()) {
            order = pay(order, cardToken);                 // new order, or recovery: payment never started
        }
        return toView(order);
    }

    @Override
    public OrderView retryPayment(UUID customerId, UUID orderId, String cardToken) {
        Objects.requireNonNull(customerId, "customerId");
        CardTokens.requireToken(cardToken);
        requireNoActiveTransaction("retryPayment");
        Order order = reconcile(requireOwnOrder(customerId, orderId).getId());
        if (order.isPaid()) {
            throw new IllegalStateException("Order " + order.getOrderNumber() + " has already been paid");
        }
        if (paymentService.findOpenPayment(order.getId(), PayableType.ORDER).isPresent()) {
            throw new IllegalStateException("The payment for order " + order.getOrderNumber()
                    + " has an unknown outcome and is being resolved; it cannot be retried yet");
        }
        Order after = pay(order, cardToken);
        return toView(after);
    }

    /** The order transaction: check out the cart, re-check and price every line, create the order. */
    private Order placeOrder(UUID customerId, String idempotencyKey) {
        try {
            return inTransaction(() -> {
                CheckedOutCart cart = cartService.checkOut(customerId);    // P3 cart lock; joins this transaction
                Map<UUID, MenuItemSummary> menu = lockAndLoadMenuItems(cart.items());
                List<String> unavailable = cart.items().stream()
                        .map(item -> menu.get(item.getMenuItemId()))
                        .filter(item -> !item.isOrderable())
                        .map(MenuItemSummary::getName)
                        .toList();
                if (!unavailable.isEmpty()) {
                    throw new ItemsUnavailableException(unavailable);      // rolls back: the cart stays open
                }
                List<OrderItem> lines = new ArrayList<>();
                for (CartItem item : cart.items()) {
                    MenuItemSummary menuItem = menu.get(item.getMenuItemId());
                    lines.add(OrderItem.of(lines.size() + 1, item.getMenuItemId(), menuItem.getName(),
                            menuItem.getPrice(), item.getQuantity()));
                }
                return orderRepository.save(new Order(newOrderNumber(), customerId, cart.cartId(), idempotencyKey,
                        lines));
            });
        } catch (EmptyCartException | OrderConflictException concurrent) {
            // A concurrent request with the same key may have placed the order (and checked out the cart) first.
            return orderRepository.findByCustomerAndIdempotencyKey(customerId, idempotencyKey).orElseThrow(() -> concurrent);
        }
    }

    /**
     * Inside the order transaction the menu repository locks each item row; locking them in id order means two
     * checkouts containing the same items can never wait for each other in a cycle.
     */
    private Map<UUID, MenuItemSummary> lockAndLoadMenuItems(List<CartItem> items) {
        Map<UUID, MenuItemSummary> menu = new HashMap<>();
        items.stream().map(CartItem::getMenuItemId).sorted(Comparator.naturalOrder())
                .forEach(id -> menu.put(id, menuService.getMenuItemSummary(id)));
        return menu;
    }

    /** Pays outside any transaction, then records the outcome. Never charges an order that is paid or has a pending attempt. */
    private Order pay(Order order, String cardToken) {
        try {
            paymentService.processCardPayment(new PaymentRequest(order.getId(), PayableType.ORDER, order.getTotal(),
                    "Order " + order.getOrderNumber()), cardToken);
        } catch (IllegalStateException refused) {
            // Refused because another request is paying, or has already paid, this order: either by the payment
            // service's own check or by the database's one-active-payment rule (PaymentConflictException). Decide from
            // the payments themselves, not from the exception type or message. Payments only move forward
            // (PENDING -> COMPLETED | FAILED), so checking "still open" first and "paid" second cannot miss the other
            // attempt finishing in between (found in P6: the reverse order could).
            if (paymentService.findOpenPayment(order.getId(), PayableType.ORDER).isPresent()) {
                throw new IllegalStateException("A payment for order " + order.getOrderNumber()
                        + " is already in progress");
            }
            Order current = reconcile(order.getId());
            if (current.isPaid()) {
                return current;
            }
            IllegalStateException finished = new IllegalStateException("A payment for order "
                    + order.getOrderNumber() + " was already in progress and has finished without success; "
                    + "reload the order and retry the payment");
            finished.addSuppressed(refused);
            throw finished;
        }
        return reconcile(order.getId());
    }

    /** Brings the stored order status in line with its payments (which are the source of truth) and returns it. */
    private Order reconcile(UUID orderId) {
        return inTransaction(() -> {
            Order order = orderRepository.findById(orderId).orElseThrow(() -> new NotFoundException("Order", orderId));
            if (order.isPaid()) {
                return order;
            }
            var before = order.getStatus();
            Optional<PaymentResult> successful = paymentService.findSuccessfulPayment(orderId, PayableType.ORDER);
            if (successful.isPresent()) {
                order.markPaid(successful.get().getPaymentId(), successful.get().getCompletedAt());
            } else if (paymentService.findOpenPayment(orderId, PayableType.ORDER).isPresent()) {
                order.markPaymentPending();
            } else {
                order.markAwaitingPayment();
            }
            return order.getStatus() == before ? order : orderRepository.save(order);   // write only on a change
        });
    }

    // ------------------------------------------------------------------ reads

    @Override
    public OrderView getOrder(UUID customerId, UUID orderId) {
        Objects.requireNonNull(customerId, "customerId");
        requireOwnOrder(customerId, orderId);
        return toView(reconcile(orderId));
    }

    @Override
    public List<OrderView> listOrders(UUID customerId) {
        return listRecentOrders(customerId, Integer.MAX_VALUE);
    }

    @Override
    public List<OrderView> listRecentOrders(UUID customerId, int limit) {
        Objects.requireNonNull(customerId, "customerId");
        if (limit < 1) {
            throw new ValidationException("limit must be at least 1");
        }
        return orderRepository.findByCustomer(customerId).stream()          // newest first
                .limit(limit)
                .map(order -> order.isPaid() ? order : reconcile(order.getId()))
                .map(this::toView)
                .toList();
    }

    /** @throws NotFoundException for an unknown order and for another customer's order alike (no information leak) */
    private Order requireOwnOrder(UUID customerId, UUID orderId) {
        return orderRepository.findById(orderId).filter(order -> order.belongsTo(customerId))
                .orElseThrow(() -> new NotFoundException("Order", orderId));
    }

    private OrderView toView(Order order) {
        List<PaymentResult> history = paymentService.getPaymentHistory(order.getId(), PayableType.ORDER);
        OrderView.Payment payment = null;
        if (!history.isEmpty()) {
            PaymentResult latest = history.get(history.size() - 1);
            PaymentResult shown = order.isPaid()
                    ? history.stream().filter(p -> p.getPaymentId().equals(order.getPaymentId())).findFirst().orElse(latest)
                    : latest;
            String receipt = shown.getCompletedAt() == null ? null
                    : paymentService.getReceipt(shown.getPaymentId()).getReceiptNumber();
            payment = new OrderView.Payment(shown.getPaymentId(), shown.getStatus(), shown.getStatusReason(), receipt,
                    shown.getAttemptedAt(), shown.getCompletedAt());
        }
        boolean canRetry = !order.isPaid() && history.stream().noneMatch(p -> p.getStatus() == PaymentStatus.PENDING);
        List<OrderView.Line> lines = order.getItems().stream()
                .map(i -> new OrderView.Line(i.getLineNumber(), i.getMenuItemId(), i.getName(), i.getUnitPrice(),
                        i.getQuantity(), i.getLineTotal()))
                .toList();
        return new OrderView(order.getId(), order.getOrderNumber(), order.getStatus(), lines, order.getSubtotal(),
                order.getTotal(), order.getPlacedAt(), order.getPaidAt(), payment, canRetry);
    }

    // ------------------------------------------------------------------ helpers

    private static void requireIdempotencyKey(String key) {
        if (key == null || key.isBlank()) {
            throw new ValidationException("An Idempotency-Key header is required for checkout");
        }
        if (!IDEMPOTENCY_KEY.matcher(key).matches()) {
            throw new ValidationException("Idempotency-Key must be 1-100 characters: letters, digits, . _ : -");
        }
    }

    /** Format {@code MC-ORD-yyyyMMdd-XXXXXXXX}; uniqueness is enforced by the database. */
    private static String newOrderNumber() {
        return "MC-ORD-" + LocalDate.now().format(ORDER_DATE) + "-"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase(Locale.ROOT);
    }

    private void requireNoActiveTransaction(String operation) {
        if (transactionManager.isTransactionActive()) {
            throw new IllegalStateException(operation + " pays through the external processor and must not run "
                    + "inside a transaction");
        }
    }

    /** Begin → work → commit; on any failure (Errors included) roll back and rethrow the original. */
    private <T> T inTransaction(Supplier<T> work) {
        Transaction transaction = transactionManager.begin();
        try {
            T result = work.get();
            transactionManager.commit(transaction);
            return result;
        } catch (RuntimeException | Error e) {
            try {
                transactionManager.rollback(transaction);
            } catch (RuntimeException rollbackFailure) {
                e.addSuppressed(rollbackFailure);
            }
            throw e;
        }
    }
}

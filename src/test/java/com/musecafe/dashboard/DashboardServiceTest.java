package com.musecafe.dashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.common.Money;
import com.musecafe.common.Role;
import com.musecafe.middleware.payment.CardTokens;
import com.musecafe.middleware.security.AccessDeniedException;
import com.musecafe.order.OrderTestFixture;
import com.musecafe.order.model.OrderStatus;
import com.musecafe.order.service.OrderView;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** {@link DashboardService} on the real account, cart, payment and order modules and one private database. */
class DashboardServiceTest {

    private final OrderTestFixture fx = new OrderTestFixture();
    private final DashboardService dashboards = new DashboardService(fx.base.accounts, fx.base.cartService,
            fx.orderService);
    private final UUID latte = fx.menuItem("Latte", "4.25");
    private final UUID muffin = fx.menuItem("Muffin", "3.50");

    @AfterEach
    void tearDown() {
        fx.close();
    }

    private static Money money(String amount) {
        return Money.of(new BigDecimal(amount));
    }

    /** Registers a customer; returns {accountId, customerId}. */
    private UUID[] registerCustomer(String first, String last) {
        UUID accountId = fx.base.accounts.registerCustomer(first.toLowerCase() + "-" + UUID.randomUUID() + "@example.com",
                "pw", first, last, null);
        return new UUID[] {accountId, fx.base.accounts.getAccountSummary(accountId).getCustomerId()};
    }

    @Test
    void aNewCustomerHasAnEmptyCartAndNoOrders() {
        UUID[] ann = registerCustomer("Ann", "Lee");
        DashboardView dashboard = dashboards.getDashboard(ann[0]);

        assertEquals(ann[1], dashboard.account().customerId());
        assertEquals("Ann Lee", dashboard.account().name());
        assertTrue(dashboard.account().email().startsWith("ann-"));
        assertNull(dashboard.cart().cartId());
        assertEquals(0, dashboard.cart().itemCount());
        assertEquals(Money.zero(), dashboard.cart().subtotal());
        assertTrue(dashboard.cart().allItemsOrderable());
        assertTrue(dashboard.recentOrders().isEmpty());
        assertTrue(fx.base.carts.findAll().isEmpty(), "viewing the dashboard never creates a cart");
    }

    @Test
    void theCartSummaryMatchesTheCart() {
        UUID[] ann = registerCustomer("Ann", "Lee");
        fx.base.cartService.addItem(ann[1], latte, 2);
        fx.base.cartService.addItem(ann[1], muffin, 3);

        DashboardView.CartSummary cart = dashboards.getDashboard(ann[0]).cart();
        assertEquals(fx.base.cartService.getCart(ann[1]).cartId(), cart.cartId());
        assertEquals(5, cart.itemCount());
        assertEquals(money("19.00"), cart.subtotal());
        assertTrue(cart.allItemsOrderable());

        fx.base.menu.setAvailability(muffin, false, null);
        DashboardView.CartSummary afterChange = dashboards.getDashboard(ann[0]).cart();
        assertFalse(afterChange.allItemsOrderable(), "follows the cart's rules");
        assertEquals(money("8.50"), afterChange.subtotal(), "only orderable lines count, as in the cart");
        assertEquals(5, afterChange.itemCount());
    }

    @Test
    void theFiveMostRecentOrdersAreShownNewestFirstWithReceipts() throws Exception {
        UUID[] ann = registerCustomer("Ann", "Lee");
        List<OrderView> placed = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            fx.base.cartService.addItem(ann[1], latte, i);
            placed.add(fx.orderService.checkout(ann[1], "order-" + i, i == 6 ? CardTokens.DECLINE : "tok_visa"));
            Thread.sleep(5);                                        // distinct placement times
        }

        List<DashboardView.RecentOrder> recent = dashboards.getDashboard(ann[0]).recentOrders();
        assertEquals(DashboardService.RECENT_ORDERS, recent.size());
        assertEquals(List.of(placed.get(5).orderId(), placed.get(4).orderId(), placed.get(3).orderId(),
                placed.get(2).orderId(), placed.get(1).orderId()),
                recent.stream().map(DashboardView.RecentOrder::orderId).toList(), "newest first; the oldest is left out");

        DashboardView.RecentOrder newest = recent.get(0);
        assertEquals(placed.get(5).orderNumber(), newest.orderNumber());
        assertEquals(OrderStatus.AWAITING_PAYMENT, newest.status());
        assertNull(newest.receiptNumber(), "no receipt for a declined order");
        assertEquals(money("25.50"), newest.total());
        assertEquals(placed.get(5).placedAt(), newest.placedAt());

        DashboardView.RecentOrder paid = recent.get(1);
        assertEquals(OrderStatus.PAID, paid.status());
        assertEquals(placed.get(4).payment().receiptNumber(), paid.receiptNumber());
        assertNotNull(paid.receiptNumber());
    }

    @Test
    void orderStatusFollowsPaymentReconciliation() {
        UUID[] ann = registerCustomer("Ann", "Lee");
        fx.base.cartService.addItem(ann[1], latte, 1);
        OrderView pending = fx.orderService.checkout(ann[1], "k1", CardTokens.ERROR);
        DashboardView.RecentOrder before = dashboards.getDashboard(ann[0]).recentOrders().get(0);
        assertEquals(OrderStatus.PAYMENT_PENDING, before.status());
        assertNull(before.receiptNumber());

        fx.paymentService.resolvePendingCardPayment(pending.payment().paymentId(), true, "STUB-AUTH-M", UUID.randomUUID());
        DashboardView.RecentOrder after = dashboards.getDashboard(ann[0]).recentOrders().get(0);
        assertEquals(OrderStatus.PAID, after.status(), "reconciled with its payment, as the order service does");
        assertNotNull(after.receiptNumber());
        assertEquals(OrderStatus.PAID, fx.orders.findById(pending.orderId()).orElseThrow().getStatus());
    }

    @Test
    void eachCustomerSeesOnlyTheirOwnData() {
        UUID[] ann = registerCustomer("Ann", "Lee");
        UUID[] bob = registerCustomer("Bob", "Ray");
        fx.base.cartService.addItem(ann[1], latte, 1);
        fx.orderService.checkout(ann[1], "ann-1", "tok_visa");
        fx.base.cartService.addItem(ann[1], muffin, 4);
        fx.base.cartService.addItem(bob[1], latte, 2);

        DashboardView annView = dashboards.getDashboard(ann[0]);
        DashboardView bobView = dashboards.getDashboard(bob[0]);
        assertEquals("Bob Ray", bobView.account().name());
        assertEquals(2, bobView.cart().itemCount());
        assertTrue(bobView.recentOrders().isEmpty(), "Ann's order is not on Bob's dashboard");
        assertEquals(4, annView.cart().itemCount());
        assertEquals(1, annView.recentOrders().size());
    }

    @Test
    void anAccountWithoutACustomerProfileHasNoDashboard() {
        // Bootstrap an administrator directly (as other tests do), who then creates a staff account (no profile).
        var repository = new com.musecafe.account.repository.jdbc.JdbcUserAccountRepository(fx.base.db.executor());
        var admin = new com.musecafe.account.model.UserAccount("admin-" + UUID.randomUUID() + "@example.com",
                "plain:pw", Role.ADMINISTRATOR);
        admin.assignRole(Role.MANAGER);
        repository.save(admin);
        UUID barista = fx.base.accounts.createStaffAccount("barista-" + UUID.randomUUID() + "@example.com", "pw",
                Role.BARISTA, admin.getId());

        assertThrows(AccessDeniedException.class, () -> dashboards.getDashboard(barista));
        assertThrows(AccessDeniedException.class, () -> dashboards.getDashboard(admin.getId()));
    }
}

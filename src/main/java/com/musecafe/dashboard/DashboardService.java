package com.musecafe.dashboard;

import com.musecafe.account.service.AccountService;
import com.musecafe.account.service.AccountSummary;
import com.musecafe.cart.service.CartService;
import com.musecafe.cart.service.CartView;
import com.musecafe.middleware.security.AccessDeniedException;
import com.musecafe.order.service.OrderService;
import com.musecafe.order.service.OrderView;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Builds the customer dashboard (Milestone 2 P6) from the existing services only: {@link AccountService} for the
 * account, {@link CartService#getCart} for the cart (current prices; nothing is created), and
 * {@link OrderService#listRecentOrders} for the latest orders (reconciled with their payments by the order service).
 * It holds no business rules of its own.
 */
public class DashboardService {

    /** How many recent orders the dashboard shows. */
    public static final int RECENT_ORDERS = 5;

    private final AccountService accountService;
    private final CartService cartService;
    private final OrderService orderService;

    public DashboardService(AccountService accountService, CartService cartService, OrderService orderService) {
        this.accountService = Objects.requireNonNull(accountService, "accountService");
        this.cartService = Objects.requireNonNull(cartService, "cartService");
        this.orderService = Objects.requireNonNull(orderService, "orderService");
    }

    /**
     * @param accountId the signed-in account (from the session)
     * @throws AccessDeniedException if the account has no customer profile
     */
    public DashboardView getDashboard(UUID accountId) {
        AccountSummary account = accountService.getAccountSummary(Objects.requireNonNull(accountId, "accountId"));
        UUID customerId = account.getCustomerId();
        if (customerId == null) {
            throw new AccessDeniedException("Only customer accounts have a dashboard");
        }
        CartView cart = cartService.getCart(customerId);
        List<DashboardView.RecentOrder> orders = orderService.listRecentOrders(customerId, RECENT_ORDERS).stream()
                .map(DashboardService::toRecentOrder)
                .toList();
        return new DashboardView(
                new DashboardView.Account(customerId, account.getDisplayName(), account.getEmail()),
                new DashboardView.CartSummary(cart.cartId(), cart.itemCount(), cart.subtotal(), cart.allItemsOrderable()),
                orders);
    }

    /** For a paid order the view's payment is the successful one (with its receipt); otherwise there is no receipt. */
    private static DashboardView.RecentOrder toRecentOrder(OrderView order) {
        String receipt = order.payment() == null ? null : order.payment().receiptNumber();
        return new DashboardView.RecentOrder(order.orderId(), order.orderNumber(), order.status(), order.total(),
                order.placedAt(), receipt);
    }
}

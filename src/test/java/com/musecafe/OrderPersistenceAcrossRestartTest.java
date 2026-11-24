package com.musecafe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.account.service.AccountService;
import com.musecafe.cart.service.CartService;
import com.musecafe.common.Money;
import com.musecafe.menu.service.MenuService;
import com.musecafe.order.model.OrderStatus;
import com.musecafe.order.service.OrderService;
import com.musecafe.order.service.OrderView;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Milestone 2 P5: orders and their history (paid and declined) survive an application restart on the same H2 file,
 * and a repeated checkout key still finds the same order. The database lives under {@code target/}.
 */
class OrderPersistenceAcrossRestartTest {

    private static ConfigurableApplicationContext start(Path dbFile) {
        return new SpringApplicationBuilder(MuseCafeApplication.class)
                .web(WebApplicationType.NONE)
                .run("--spring.datasource.url=jdbc:h2:file:" + dbFile.toAbsolutePath() + ";LOCK_TIMEOUT=10000",
                        "--spring.h2.console.enabled=false", "--musecafe.sample-data.enabled=false");
    }

    @Test
    void ordersAndHistorySurviveAnApplicationRestart() throws Exception {
        Path dir = Path.of("target", "restart-test-db");
        Files.createDirectories(dir);
        Path dbFile = dir.resolve("orders-" + UUID.randomUUID());

        UUID customerId;
        OrderView paid;
        OrderView declined;
        try (ConfigurableApplicationContext first = start(dbFile)) {
            String url = first.getEnvironment().getProperty("spring.datasource.url");
            assertTrue(url != null && url.contains(dbFile.getFileName().toString()), "own database file: " + url);
            AccountService accounts = first.getBean(AccountService.class);
            MenuService menu = first.getBean(MenuService.class);
            CartService carts = first.getBean(CartService.class);
            OrderService orders = first.getBean(OrderService.class);

            UUID accountId = accounts.registerCustomer("restart-order-" + UUID.randomUUID() + "@example.com", "pw",
                    "Ada", "Lovelace", null);
            customerId = accounts.getAccountSummary(accountId).getCustomerId();
            UUID category = menu.createCategory("Coffee", null, 1, null);
            UUID latte = menu.addMenuItem(category, "Latte", null, Money.of(new BigDecimal("4.25")), null);
            carts.addItem(customerId, latte, 2);
            paid = orders.checkout(customerId, "restart-1", "tok_visa");
            carts.addItem(customerId, latte, 1);
            declined = orders.checkout(customerId, "restart-2", "tok_decline");
            menu.updatePrice(latte, Money.of(new BigDecimal("5.00")), null);
        }

        try (ConfigurableApplicationContext second = start(dbFile)) {
            OrderService orders = second.getBean(OrderService.class);
            OrderView paidAfter = orders.getOrder(customerId, paid.orderId());
            assertEquals(OrderStatus.PAID, paidAfter.status());
            assertEquals(paid.items(), paidAfter.items(), "lines and historical prices intact");
            assertEquals(paid.payment().receiptNumber(), paidAfter.payment().receiptNumber());
            assertEquals(List.of(declined.orderId(), paid.orderId()),
                    orders.listOrders(customerId).stream().map(OrderView::orderId).toList(), "history, newest first");
            assertEquals(declined.orderId(), orders.checkout(customerId, "restart-2", "tok_visa").orderId(),
                    "the idempotency key still finds the same order after a restart");
            assertEquals(OrderStatus.PAID, orders.retryPayment(customerId, declined.orderId(), "tok_visa").status());
        }
    }
}

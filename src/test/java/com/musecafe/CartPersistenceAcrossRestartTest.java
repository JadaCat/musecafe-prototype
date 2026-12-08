package com.musecafe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.account.service.AccountService;
import com.musecafe.cart.service.CartService;
import com.musecafe.cart.service.CartView;
import com.musecafe.common.Money;
import com.musecafe.menu.service.MenuService;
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
 * Milestone 2 P3: a cart filled through the Spring-wired services is still there, unchanged, after the application
 * is shut down and started again on the same H2 file. The database lives under {@code target/}, never {@code ./data}.
 */
class CartPersistenceAcrossRestartTest {

    private static ConfigurableApplicationContext start(Path dbFile) {
        return new SpringApplicationBuilder(MuseCafeApplication.class)
                .web(WebApplicationType.NONE)
                .run("--spring.datasource.url=jdbc:h2:file:" + dbFile.toAbsolutePath() + ";LOCK_TIMEOUT=10000",
                        "--spring.h2.console.enabled=false", "--musecafe.sample-data.enabled=false");
    }

    @Test
    void cartContentsSurviveAnApplicationRestart() throws Exception {
        Path dir = Path.of("target", "restart-test-db");
        Files.createDirectories(dir);
        Path dbFile = dir.resolve("cart-" + UUID.randomUUID());

        UUID customerId;
        CartView before;
        try (ConfigurableApplicationContext first = start(dbFile)) {
            String url = first.getEnvironment().getProperty("spring.datasource.url");
            assertTrue(url != null && url.contains(dbFile.getFileName().toString()), "own database file: " + url);
            AccountService accounts = first.getBean(AccountService.class);
            MenuService menu = first.getBean(MenuService.class);
            CartService carts = first.getBean(CartService.class);

            UUID accountId = accounts.registerCustomer("restart-cart-" + UUID.randomUUID() + "@example.com", "pw",
                    "Ada", "Lovelace", null);
            customerId = accounts.getAccountSummary(accountId).getCustomerId();
            UUID category = menu.createCategory("Coffee", null, 1, null);
            UUID latte = menu.addMenuItem(category, "Latte", null, Money.of(new BigDecimal("4.25")), null);
            UUID muffin = menu.addMenuItem(category, "Muffin", null, Money.of(new BigDecimal("3.50")), null);
            carts.addItem(customerId, latte, 2);
            carts.addItem(customerId, muffin, 1);
            before = carts.getCart(customerId);
        }

        try (ConfigurableApplicationContext second = start(dbFile)) {
            CartView after = second.getBean(CartService.class).getCart(customerId);
            assertEquals(before.cartId(), after.cartId());
            assertEquals(before.items(), after.items(), "same lines, quantities, order and prices");
            assertEquals(List.of("Latte", "Muffin"), after.items().stream().map(CartView.Line::name).toList());
            assertEquals(Money.of(new BigDecimal("12.00")), after.subtotal());
        }
    }
}

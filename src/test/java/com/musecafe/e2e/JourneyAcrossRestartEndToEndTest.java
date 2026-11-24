package com.musecafe.e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.musecafe.MuseCafeApplication;
import com.musecafe.common.Money;
import com.musecafe.menu.service.MenuService;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Milestone 2 P7: cart and order history survive an application restart, observed through the real HTTP API.
 * The full web application is started twice on a random port and on the same throwaway H2 file under
 * {@code target/} (never {@code ./data}). Sessions are in memory by design, so the customer signs in again.
 */
class JourneyAcrossRestartEndToEndTest {

    private static ConfigurableApplicationContext start(Path dbFile) {
        return new SpringApplicationBuilder(MuseCafeApplication.class)
                .run("--server.port=0",
                        "--spring.datasource.url=jdbc:h2:file:" + dbFile.toAbsolutePath() + ";LOCK_TIMEOUT=10000",
                        "--spring.h2.console.enabled=false", "--musecafe.sample-data.enabled=false");
    }

    private static ApiClient client(ConfigurableApplicationContext context) {
        return new ApiClient(((WebServerApplicationContext) context).getWebServer().getPort());
    }

    private static String login(ApiClient api, String email, String password) {
        ApiClient.Result login = api.post("/api/auth/login", null,
                "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
        assertEquals(200, login.status(), login.toString());
        return login.data().get("token").asText();
    }

    @Test
    void cartAndOrderHistorySurviveARestart() throws Exception {
        Path dir = Path.of("target", "restart-test-db");
        Files.createDirectories(dir);
        Path dbFile = dir.resolve("journey-" + UUID.randomUUID());
        String email = "restart-journey-" + UUID.randomUUID() + "@example.com";
        String password = "Restart-Pass-1";

        String oldToken;
        JsonNode orderBefore;
        JsonNode cartBefore;
        try (ConfigurableApplicationContext first = start(dbFile)) {
            assertTrue(first.getEnvironment().getProperty("spring.datasource.url").contains(dbFile.getFileName().toString()));
            MenuService menu = first.getBean(MenuService.class);
            UUID category = menu.createCategory("Coffee", null, 1, null);
            UUID latte = menu.addMenuItem(category, "Latte", null, Money.of(new BigDecimal("4.25")), null);
            UUID muffin = menu.addMenuItem(category, "Muffin", null, Money.of(new BigDecimal("3.50")), null);

            ApiClient api = client(first);
            assertEquals(201, api.post("/api/accounts", null, "{\"email\":\"" + email + "\",\"password\":\"" + password
                    + "\",\"firstName\":\"Ada\",\"lastName\":\"Lovelace\"}").status());
            oldToken = login(api, email, password);
            api.post("/api/cart/items", oldToken, "{\"menuItemId\":\"" + latte + "\",\"quantity\":2}");
            orderBefore = api.post("/api/checkout", oldToken, "{\"cardToken\":\"tok_visa\"}",
                    Map.of("Idempotency-Key", "restart-1")).data();
            assertEquals("PAID", orderBefore.get("status").asText());
            api.post("/api/cart/items", oldToken, "{\"menuItemId\":\"" + muffin + "\",\"quantity\":3}");
            cartBefore = api.get("/api/cart", oldToken).data();
            menu.updatePrice(latte, Money.of(new BigDecimal("5.00")), null);    // later price change
        }

        try (ConfigurableApplicationContext second = start(dbFile)) {
            ApiClient api = client(second);
            assertEquals(401, api.get("/api/dashboard", oldToken).status(), "sessions are in memory: sign in again");
            String token = login(api, email, password);

            JsonNode cart = api.get("/api/cart", token).data();
            assertEquals(cartBefore, cart, "the open cart is unchanged");
            assertEquals("10.50", cart.get("subtotal").asText());

            String orderId = orderBefore.get("orderId").asText();
            JsonNode order = api.get("/api/orders/" + orderId, token).data();
            assertEquals(orderBefore, order, "the order, its historical price and receipt are unchanged");
            assertEquals("8.50", order.get("total").asText(), "not repriced at 5.00");
            assertEquals(1, api.get("/api/orders", token).data().size());
            JsonNode dashboard = api.get("/api/dashboard", token).data();
            assertEquals(orderId, dashboard.at("/recentOrders/0/orderId").asText());
            assertEquals(3, dashboard.at("/cart/itemCount").asInt());
            assertEquals(orderId, api.post("/api/checkout", token, "{\"cardToken\":\"tok_visa\"}",
                    Map.of("Idempotency-Key", "restart-1")).data().get("orderId").asText(),
                    "the idempotency key still finds the same order");
        }
    }
}

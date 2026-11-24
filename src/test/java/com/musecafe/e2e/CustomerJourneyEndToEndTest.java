package com.musecafe.e2e;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.musecafe.account.model.UserAccount;
import com.musecafe.account.repository.UserAccountRepository;
import com.musecafe.account.service.AccountService;
import com.musecafe.common.Money;
import com.musecafe.common.Role;
import com.musecafe.menu.service.MenuService;
import com.musecafe.middleware.security.PasswordHasher;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Milestone 2 P7: the customer journey (Login → Dashboard → Menu → Cart → Checkout → Order Confirmation) over the
 * real HTTP API of the running application (real Tomcat on a random port), on the isolated in-memory test database.
 * <p>
 * Only test set-up uses Java beans directly: the menu (there is no HTTP menu administration in the customer journey;
 * development sample data is never loaded into tests) and, for the 403 scenario, a staff account (accounts other than
 * customers are created by an administrator). Everything the customer does goes through HTTP.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CustomerJourneyEndToEndTest {

    private static final Pattern MONEY = Pattern.compile("\\d+\\.\\d{2}");
    private static final Set<String> MONEY_FIELDS = Set.of("price", "unitPrice", "lineTotal", "subtotal", "total");

    @LocalServerPort
    private int port;

    @Autowired
    private MenuService menuService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private UserAccountRepository accountRepository;

    @Autowired
    private PasswordHasher passwordHasher;

    private ApiClient api;
    private String category;
    private UUID latte;
    private UUID muffin;
    private UUID flatWhite;
    private UUID espresso;

    @BeforeEach
    void setUp() {
        api = new ApiClient(port);
        category = "Journey " + UUID.randomUUID();
        UUID categoryId = menuService.createCategory(category, "End-to-end test menu", 1, null);
        latte = menuService.addMenuItem(categoryId, "Latte", null, Money.of(new BigDecimal("4.25")), null);
        muffin = menuService.addMenuItem(categoryId, "Blueberry Muffin", null, Money.of(new BigDecimal("3.5")), null);
        flatWhite = menuService.addMenuItem(categoryId, "Flat White", null, Money.of(new BigDecimal("4.75")), null);
        espresso = menuService.addMenuItem(categoryId, "Espresso", null, Money.of(new BigDecimal("3")), null);
    }

    // ------------------------------------------------------------------ helpers (all over HTTP)

    private record Customer(String email, String password, UUID accountId) {
    }

    private Customer register(String first, String last) {
        String email = first.toLowerCase() + "-" + UUID.randomUUID() + "@example.com";
        String password = "Journey-Pass-1";
        ApiClient.Result created = api.post("/api/accounts", null, "{\"email\":\"" + email + "\",\"password\":\""
                + password + "\",\"firstName\":\"" + first + "\",\"lastName\":\"" + last + "\"}");
        assertEquals(201, created.status(), created.toString());
        return new Customer(email, password, UUID.fromString(created.data().get("id").asText()));
    }

    private String login(String email, String password) {
        ApiClient.Result login = api.post("/api/auth/login", null,
                "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
        assertEquals(200, login.status(), login.toString());
        return login.data().get("token").asText();
    }

    private String registerAndLogin(String first, String last) {
        Customer customer = register(first, last);
        return login(customer.email(), customer.password());
    }

    private ApiClient.Result addToCart(String token, UUID item, int quantity) {
        return api.post("/api/cart/items", token, "{\"menuItemId\":\"" + item + "\",\"quantity\":" + quantity + "}");
    }

    private ApiClient.Result checkout(String token, String key, String cardToken) {
        return api.post("/api/checkout", token, "{\"cardToken\":\"" + cardToken + "\"}", Map.of("Idempotency-Key", key));
    }

    /** Every money field anywhere in the JSON is a string with exactly two decimals. */
    private static void assertMoneyFormatting(JsonNode node, List<String> seen) {
        if (node == null) {
            return;
        }
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                if (MONEY_FIELDS.contains(field.getKey()) && !field.getValue().isNull()) {
                    assertTrue(field.getValue().isTextual(), field.getKey() + " must be a JSON string: " + node);
                    assertTrue(MONEY.matcher(field.getValue().asText()).matches(),
                            field.getKey() + " must have two decimals: " + field.getValue());
                    seen.add(field.getKey());
                }
                assertMoneyFormatting(field.getValue(), seen);
            }
        } else if (node.isArray()) {
            node.forEach(child -> assertMoneyFormatting(child, seen));
        }
    }

    private List<JsonNode> ourMenuItems() {
        ApiClient.Result menu = api.get("/api/menu", null);
        assertEquals(200, menu.status());
        List<JsonNode> items = new ArrayList<>();
        menu.data().forEach(item -> {
            if (item.get("categoryName").asText().equals(category)) {
                items.add(item);
            }
        });
        return items;
    }

    // ------------------------------------------------------------------ the journey

    @Test
    void completeCustomerJourneyOverHttp() {
        // 1. Registration
        Customer ann = register("Ann", "Lee");

        // 2. Login
        String token = login(ann.email(), ann.password());
        ApiClient.Result me = api.get("/api/me", token);
        assertEquals(200, me.status());
        assertEquals(ann.accountId().toString(), me.data().get("accountId").asText());
        String customerId = me.data().get("customerId").asText();

        // 3. Dashboard (new customer)
        ApiClient.Result dashboard = api.get("/api/dashboard", token);
        assertEquals(200, dashboard.status(), dashboard.toString());
        assertEquals("Ann Lee", dashboard.data().at("/account/name").asText());
        assertEquals(ann.email(), dashboard.data().at("/account/email").asText());
        assertEquals(customerId, dashboard.data().at("/account/customerId").asText());
        assertTrue(dashboard.data().at("/cart/cartId").isNull());
        assertEquals("0.00", dashboard.data().at("/cart/subtotal").asText());
        assertTrue(dashboard.data().get("recentOrders").isEmpty());

        // 4. Menu (public, ordered by name inside the category, exact prices)
        List<JsonNode> menu = ourMenuItems();
        assertEquals(List.of("Blueberry Muffin", "Espresso", "Flat White", "Latte"),
                menu.stream().map(i -> i.get("name").asText()).toList());
        assertEquals("3.00", menu.get(1).get("price").asText());
        assertTrue(menu.stream().allMatch(i -> i.get("orderable").asBoolean()));

        // 5. Add several items
        assertEquals(200, addToCart(token, latte, 1).status());
        assertEquals(200, addToCart(token, muffin, 2).status());
        ApiClient.Result added = addToCart(token, flatWhite, 1);
        assertEquals(200, added.status());
        assertEquals(4, added.data().get("itemCount").asInt());

        // 6. Update quantities (raise one, remove one with quantity 0)
        assertEquals(3, api.put("/api/cart/items/" + latte, token, "{\"quantity\":3}").data().at("/items/0/quantity").asInt());
        ApiClient.Result removed = api.put("/api/cart/items/" + flatWhite, token, "{\"quantity\":0}");
        assertEquals(200, removed.status());
        assertEquals(2, removed.data().get("items").size());

        // 7. Cart subtotal: 3 x 4.25 + 2 x 3.50 = 19.75
        ApiClient.Result cart = api.get("/api/cart", token);
        assertEquals("19.75", cart.data().get("subtotal").asText());
        assertEquals(5, cart.data().get("itemCount").asInt());
        assertTrue(cart.data().get("allItemsOrderable").asBoolean());
        assertEquals("12.75", cart.data().at("/items/0/lineTotal").asText());
        String cartId = cart.data().get("cartId").asText();

        // 8. Checkout with a successful simulated payment
        ApiClient.Result order = checkout(token, "journey-" + UUID.randomUUID(), "tok_visa");
        assertEquals(200, order.status(), order.toString());
        assertEquals("PAID", order.data().get("status").asText());
        assertEquals("19.75", order.data().get("total").asText());
        assertEquals("COMPLETED", order.data().at("/payment/status").asText());
        String orderId = order.data().get("orderId").asText();
        String orderNumber = order.data().get("orderNumber").asText();
        String receipt = order.data().at("/payment/receiptNumber").asText();
        assertTrue(orderNumber.matches("MC-ORD-\\d{8}-[0-9A-F]{8}"), orderNumber);
        assertTrue(receipt.matches("MC-\\d{8}-[0-9A-F]{8}"), receipt);

        // 9. Order confirmation with receipt
        ApiClient.Result confirmation = api.get("/api/orders/" + orderId, token);
        assertEquals(200, confirmation.status());
        assertEquals(orderNumber, confirmation.data().get("orderNumber").asText());
        assertEquals(receipt, confirmation.data().at("/payment/receiptNumber").asText());
        assertEquals(List.of("Latte", "Blueberry Muffin"),
                List.of(confirmation.data().at("/items/0/name").asText(), confirmation.data().at("/items/1/name").asText()));
        assertEquals("4.25", confirmation.data().at("/items/0/unitPrice").asText());
        assertNotNull(confirmation.data().get("paidAt").asText());
        assertFalse(confirmation.data().get("canRetryPayment").asBoolean());

        // 10. Order history and the dashboard afterwards
        ApiClient.Result history = api.get("/api/orders", token);
        assertEquals(1, history.data().size());
        assertEquals(orderId, history.data().at("/0/orderId").asText());
        ApiClient.Result after = api.get("/api/dashboard", token);
        assertEquals(orderId, after.data().at("/recentOrders/0/orderId").asText());
        assertEquals("PAID", after.data().at("/recentOrders/0/status").asText());
        assertEquals(receipt, after.data().at("/recentOrders/0/receiptNumber").asText());
        assertTrue(after.data().at("/cart/cartId").isNull(), "the cart " + cartId + " was checked out");
        assertEquals(0, api.get("/api/cart", token).data().get("itemCount").asInt());

        List<String> moneyFields = new ArrayList<>();
        for (ApiClient.Result result : List.of(dashboard, cart, order, confirmation, history, after)) {
            assertMoneyFormatting(result.body(), moneyFields);
        }
        assertTrue(moneyFields.containsAll(List.of("unitPrice", "lineTotal", "subtotal", "total")), moneyFields.toString());

        // 11. Logout invalidates the session
        assertEquals(200, api.post("/api/auth/logout", token, null).status());
        for (String path : List.of("/api/dashboard", "/api/cart", "/api/orders", "/api/orders/" + orderId, "/api/me")) {
            ApiClient.Result refused = api.get(path, token);
            assertEquals(401, refused.status(), path);
            assertEquals("Bearer", refused.headers().firstValue("WWW-Authenticate").orElse(null));
        }
        assertEquals(200, api.get("/api/menu", null).status(), "the menu stays public");
    }

    // ------------------------------------------------------------------ additional scenarios

    @Test
    void declinedPaymentFollowedByASuccessfulRetry() {
        String token = registerAndLogin("Dee", "Cline");
        addToCart(token, latte, 2);
        ApiClient.Result declined = checkout(token, "decline-1", "tok_decline");
        assertEquals(200, declined.status());
        assertEquals("AWAITING_PAYMENT", declined.data().get("status").asText());
        assertEquals("FAILED", declined.data().at("/payment/status").asText());
        assertTrue(declined.data().get("canRetryPayment").asBoolean());
        String orderId = declined.data().get("orderId").asText();

        ApiClient.Result retried = api.post("/api/orders/" + orderId + "/payment", token, "{\"cardToken\":\"tok_visa\"}");
        assertEquals(200, retried.status(), retried.toString());
        assertEquals("PAID", retried.data().get("status").asText());
        assertTrue(retried.data().at("/payment/receiptNumber").isTextual());
        assertEquals(409, api.post("/api/orders/" + orderId + "/payment", token, "{\"cardToken\":\"tok_visa\"}").status(),
                "a paid order is never charged again");
    }

    @Test
    void anUnknownPaymentOutcomeStaysPending() {
        String token = registerAndLogin("Uma", "Known");
        addToCart(token, espresso, 1);
        ApiClient.Result pending = checkout(token, "unknown-1", "tok_error");
        assertEquals(200, pending.status());
        assertEquals("PAYMENT_PENDING", pending.data().get("status").asText());
        assertFalse(pending.data().get("canRetryPayment").asBoolean());
        String orderId = pending.data().get("orderId").asText();

        ApiClient.Result retry = api.post("/api/orders/" + orderId + "/payment", token, "{\"cardToken\":\"tok_visa\"}");
        assertEquals(409, retry.status());
        assertTrue(retry.errorMessage().contains("unknown outcome"), retry.errorMessage());
        assertEquals("PAYMENT_PENDING", checkout(token, "unknown-1", "tok_visa").data().get("status").asText(),
                "repeating the checkout does not retry it");
        assertEquals("PAYMENT_PENDING", api.get("/api/orders/" + orderId, token).data().get("status").asText());
        assertEquals("PAYMENT_PENDING", api.get("/api/dashboard", token).data().at("/recentOrders/0/status").asText());
    }

    @Test
    void duplicateCheckoutRequestsWithTheSameKeyCreateOneOrder() throws Exception {
        String token = registerAndLogin("Dup", "Licate");
        addToCart(token, latte, 1);
        addToCart(token, muffin, 1);

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<ApiClient.Result>> requests = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                requests.add(() -> checkout(token, "double-submit", "tok_visa"));
            }
            List<ApiClient.Result> results = new ArrayList<>();
            for (Future<ApiClient.Result> f : pool.invokeAll(requests, 60, TimeUnit.SECONDS)) {
                results.add(f.get());
            }
            Set<String> orderIds = new java.util.HashSet<>();
            for (ApiClient.Result r : results) {
                if (r.status() == 200) {
                    orderIds.add(r.data().get("orderId").asText());
                } else {
                    assertEquals(409, r.status(), r.toString());
                    assertTrue(r.errorMessage().contains("already in progress"), r.errorMessage());
                }
            }
            assertEquals(1, orderIds.size(), "every successful answer names the same order: " + results);
        } finally {
            pool.shutdownNow();
        }

        ApiClient.Result again = checkout(token, "double-submit", "tok_visa");
        assertEquals(200, again.status());
        assertEquals("PAID", again.data().get("status").asText());
        ApiClient.Result history = api.get("/api/orders", token);
        assertEquals(1, history.data().size(), "one order");
        assertEquals(again.data().get("orderId").asText(), history.data().at("/0/orderId").asText());
    }

    @Test
    void unauthenticatedRequestsAre401() {
        UUID someId = UUID.randomUUID();
        List<ApiClient.Result> results = List.of(
                api.get("/api/me", null),
                api.post("/api/auth/logout", null, null),
                api.get("/api/dashboard", null),
                api.get("/api/cart", null),
                addToCart(null, latte, 1),
                api.put("/api/cart/items/" + latte, null, "{\"quantity\":1}"),
                api.delete("/api/cart/items/" + latte, null),
                api.delete("/api/cart", null),
                checkout(null, "k", "tok_visa"),
                api.get("/api/orders", null),
                api.get("/api/orders/" + someId, null),
                api.post("/api/orders/" + someId + "/payment", null, "{\"cardToken\":\"tok_visa\"}"),
                api.get("/api/dashboard", "expired-or-forged-token"));
        for (ApiClient.Result r : results) {
            assertEquals(401, r.status(), r.toString());
            assertEquals(401, r.body().at("/error/status").asInt());
        }
        ApiClient.Result wrongPassword = api.post("/api/auth/login", null,
                "{\"email\":\"nobody@example.com\",\"password\":\"wrong\"}");
        assertEquals(401, wrongPassword.status());
        assertEquals("Invalid email or password", wrongPassword.errorMessage());
    }

    @Test
    void signedInStaffWithoutACustomerProfileGet403() {
        UserAccount admin = new UserAccount("admin-" + UUID.randomUUID() + "@example.com",
                passwordHasher.hash("Admin-Pass-1"), Role.ADMINISTRATOR);
        admin.assignRole(Role.MANAGER);
        accountRepository.save(admin);
        String baristaEmail = "barista-" + UUID.randomUUID() + "@example.com";
        accountService.createStaffAccount(baristaEmail, "Barista-Pass-1", Role.BARISTA, admin.getId());
        String barista = login(baristaEmail, "Barista-Pass-1");

        assertEquals(200, api.get("/api/me", barista).status(), "staff can sign in");
        for (ApiClient.Result r : List.of(api.get("/api/dashboard", barista), api.get("/api/cart", barista),
                addToCart(barista, latte, 1), checkout(barista, "staff-1", "tok_visa"), api.get("/api/orders", barista))) {
            assertEquals(403, r.status(), r.toString());
        }
    }

    @Test
    void customersCannotAccessOtherCustomersOrders() {
        String ann = registerAndLogin("Ann", "Own");
        String bob = registerAndLogin("Bob", "Other");
        addToCart(ann, latte, 1);
        String annsOrder = checkout(ann, "ann-1", "tok_decline").data().get("orderId").asText();

        assertEquals(404, api.get("/api/orders/" + annsOrder, bob).status());
        assertEquals(404, api.post("/api/orders/" + annsOrder + "/payment", bob, "{\"cardToken\":\"tok_visa\"}").status());
        assertEquals(404, api.get("/api/orders/" + UUID.randomUUID(), bob).status(), "same answer as a missing order");
        assertTrue(api.get("/api/orders", bob).data().isEmpty());
        assertTrue(api.get("/api/dashboard", bob).data().get("recentOrders").isEmpty());
        assertEquals("AWAITING_PAYMENT", api.get("/api/orders/" + annsOrder, ann).data().get("status").asText(),
                "Bob's attempt changed nothing");
    }

    @Test
    void checkoutWithAnUnavailableItemAndWithAnEmptyCart() {
        String token = registerAndLogin("Una", "Vailable");
        ApiClient.Result empty = checkout(token, "empty-1", "tok_visa");
        assertEquals(409, empty.status());
        assertEquals("The cart is empty", empty.errorMessage());

        addToCart(token, latte, 1);
        addToCart(token, espresso, 2);
        menuService.setAvailability(espresso, false, null);               // made unavailable by staff meanwhile
        ApiClient.Result cart = api.get("/api/cart", token);
        assertFalse(cart.data().get("allItemsOrderable").asBoolean());
        assertEquals("4.25", cart.data().get("subtotal").asText(), "only orderable lines count");

        ApiClient.Result blocked = checkout(token, "unavailable-1", "tok_visa");
        assertEquals(409, blocked.status());
        assertTrue(blocked.errorMessage().contains("Espresso"), blocked.errorMessage());
        assertTrue(api.get("/api/orders", token).data().isEmpty(), "no order was created");
        assertEquals(3, api.get("/api/cart", token).data().get("itemCount").asInt(), "the cart is unchanged");

        api.delete("/api/cart/items/" + espresso, token);
        ApiClient.Result paid = checkout(token, "unavailable-1", "tok_visa");
        assertEquals("PAID", paid.data().get("status").asText(), "after removing the item, checkout succeeds");
        assertEquals("4.25", paid.data().get("total").asText());
        menuService.setAvailability(espresso, true, null);
    }

    @Test
    void moneyIsAlwaysAnExactTwoDecimalString() {
        String token = registerAndLogin("Mo", "Ney");
        addToCart(token, espresso, 3);                                    // 3.00 x 3
        ApiClient.Result cart = api.get("/api/cart", token);
        assertEquals("3.00", cart.data().at("/items/0/unitPrice").asText());
        assertEquals("9.00", cart.data().at("/items/0/lineTotal").asText());
        assertEquals("9.00", cart.data().get("subtotal").asText());
        ApiClient.Result order = checkout(token, "money-1", "tok_visa");
        assertEquals("9.00", order.data().get("total").asText());
        assertEquals("9.00", order.data().get("subtotal").asText());

        List<String> seen = new ArrayList<>();
        for (ApiClient.Result r : List.of(api.get("/api/menu", null), cart, order,
                api.get("/api/orders", token), api.get("/api/dashboard", token))) {
            assertMoneyFormatting(r.body(), seen);
        }
        assertTrue(seen.containsAll(MONEY_FIELDS), "all money fields were checked: " + seen);
    }
}

package com.musecafe.web;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.musecafe.account.service.AccountService;
import com.musecafe.cart.service.CartService;
import com.musecafe.common.Money;
import com.musecafe.common.Role;
import com.musecafe.menu.service.MenuService;
import com.musecafe.middleware.security.AuthenticatedPrincipal;
import com.musecafe.middleware.security.SessionManager;
import com.musecafe.order.service.OrderService;
import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

/** {@code GET /api/dashboard} over HTTP, against the isolated in-memory test database. */
@SpringBootTest
@AutoConfigureMockMvc
class DashboardApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private AccountService accountService;

    @Autowired
    private MenuService menuService;

    @Autowired
    private CartService cartService;

    @Autowired
    private OrderService orderService;

    @Autowired
    private SessionManager sessions;

    private UUID latte;
    private UUID muffin;

    @BeforeEach
    void menu() {
        UUID category = menuService.createCategory("Dashboard test " + UUID.randomUUID(), null, 70, null);
        latte = menuService.addMenuItem(category, "Latte", null, Money.of(new BigDecimal("4.25")), null);
        muffin = menuService.addMenuItem(category, "Muffin", null, Money.of(new BigDecimal("3.5")), null);
    }

    private record Customer(String token, UUID customerId, String email) {
    }

    private Customer customer(String first, String last) {
        String email = first.toLowerCase() + "-" + UUID.randomUUID() + "@example.com";
        UUID accountId = accountService.registerCustomer(email, "pw-12345", first, last, null);
        String token = sessions.createSession(new AuthenticatedPrincipal(accountId, email, Set.of(Role.CUSTOMER)))
                .getToken();
        return new Customer(token, accountService.getAccountSummary(accountId).getCustomerId(), email);
    }

    private JsonNode dashboard(String token) throws Exception {
        return json.readTree(mvc.perform(get("/api/dashboard").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");
    }

    @Test
    void aNewCustomerGetsAValidEmptyDashboard() throws Exception {
        Customer ann = customer("Ann", "Lee");
        mvc.perform(get("/api/dashboard").header("Authorization", "Bearer " + ann.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.account.customerId").value(ann.customerId().toString()))
                .andExpect(jsonPath("$.data.account.name").value("Ann Lee"))
                .andExpect(jsonPath("$.data.account.email").value(ann.email()))
                .andExpect(jsonPath("$.data.cart.cartId").value(nullValue()))
                .andExpect(jsonPath("$.data.cart.itemCount").value(0))
                .andExpect(jsonPath("$.data.cart.subtotal").value("0.00"))
                .andExpect(jsonPath("$.data.cart.allItemsOrderable").value(true))
                .andExpect(jsonPath("$.data.recentOrders").isEmpty());
    }

    @Test
    void cartAndRecentOrdersWithExactMoneyStrings() throws Exception {
        Customer ann = customer("Ann", "Lee");
        cartService.addItem(ann.customerId(), latte, 2);
        String receipt = orderService.checkout(ann.customerId(), "dash-1", "tok_visa").payment().receiptNumber();
        cartService.addItem(ann.customerId(), latte, 1);
        cartService.addItem(ann.customerId(), muffin, 2);

        JsonNode data = dashboard(ann.token());
        assertTrue(data.at("/cart/cartId").isTextual());
        assertEquals(3, data.at("/cart/itemCount").asInt());
        assertTrue(data.at("/cart/subtotal").isTextual(), "money is a JSON string");
        assertEquals("11.25", data.at("/cart/subtotal").asText());
        JsonNode order = data.at("/recentOrders/0");
        assertEquals("PAID", order.get("status").asText());
        assertEquals("8.50", order.get("total").asText());
        assertTrue(order.get("total").isTextual());
        assertEquals(receipt, order.get("receiptNumber").asText());
        assertTrue(order.get("orderNumber").asText().startsWith("MC-ORD-"));
        assertTrue(order.get("placedAt").isTextual());
        assertEquals(java.util.List.of("orderId", "orderNumber", "placedAt", "receiptNumber", "status", "total"),
                sortedFields(order), "only the summary fields");
    }

    @Test
    void unauthenticatedIs401AndNonCustomersAre403() throws Exception {
        mvc.perform(get("/api/dashboard"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"));
        mvc.perform(get("/api/dashboard").header("Authorization", "Bearer not-a-session"))
                .andExpect(status().isUnauthorized());

        String manager = sessions.createSession(new AuthenticatedPrincipal(UUID.randomUUID(), "m@example.com",
                Set.of(Role.MANAGER))).getToken();
        mvc.perform(get("/api/dashboard").header("Authorization", "Bearer " + manager))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.status").value(403));
    }

    @Test
    void eachCustomerSeesOnlyTheirOwnDashboardWhateverTheRequestSays() throws Exception {
        Customer ann = customer("Ann", "Lee");
        Customer bob = customer("Bob", "Ray");
        cartService.addItem(bob.customerId(), muffin, 4);
        orderService.checkout(bob.customerId(), "bob-1", "tok_visa");

        JsonNode annView = json.readTree(mvc.perform(get("/api/dashboard?customerId=" + bob.customerId())
                        .header("Authorization", "Bearer " + ann.token()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");
        assertEquals(ann.customerId().toString(), annView.at("/account/customerId").asText(),
                "a customerId in the request is ignored");
        assertEquals("Ann Lee", annView.at("/account/name").asText());
        assertEquals(0, annView.at("/cart/itemCount").asInt());
        assertTrue(annView.get("recentOrders").isEmpty(), "Bob's order is not on Ann's dashboard");
        assertEquals(1, dashboard(bob.token()).get("recentOrders").size());
    }

    private static java.util.List<String> sortedFields(JsonNode node) {
        java.util.List<String> names = new java.util.ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        names.sort(String::compareTo);
        return names;
    }
}

package com.musecafe.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Checkout and order endpoints over HTTP, against the isolated in-memory test database. */
@SpringBootTest
@AutoConfigureMockMvc
class OrderApiTest {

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
    private SessionManager sessions;

    private UUID latte;
    private UUID muffin;

    @BeforeEach
    void menu() {
        UUID category = menuService.createCategory("Order test " + UUID.randomUUID(), null, 60, null);
        latte = menuService.addMenuItem(category, "Latte", null, Money.of(new BigDecimal("4.25")), null);
        muffin = menuService.addMenuItem(category, "Muffin", null, Money.of(new BigDecimal("3.5")), null);
    }

    /** A signed-in customer with Latte x2 and Muffin x1 in the cart. */
    private String customerWithCart() {
        UUID accountId = accountService.registerCustomer("order-" + UUID.randomUUID() + "@example.com", "pw-12345",
                "Ann", "Lee", null);
        UUID customerId = accountService.getAccountSummary(accountId).getCustomerId();
        cartService.addItem(customerId, latte, 2);
        cartService.addItem(customerId, muffin, 1);
        return sessions.createSession(new AuthenticatedPrincipal(accountId, "x@example.com", Set.of(Role.CUSTOMER)))
                .getToken();
    }

    private ResultActions checkout(String token, String key, String cardToken) throws Exception {
        var request = post("/api/checkout").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"cardToken\":\"" + cardToken + "\"}");
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return mvc.perform(request);
    }

    private JsonNode data(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("data");
    }

    @Test
    void checkoutConfirmationAndOrderHistory() throws Exception {
        String token = customerWithCart();
        JsonNode order = data(checkout(token, "web-1", "tok_visa")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PAID"))
                .andExpect(jsonPath("$.data.orderNumber").isString())
                .andExpect(jsonPath("$.data.items[0].name").value("Latte"))
                .andExpect(jsonPath("$.data.items[0].unitPrice").value("4.25"))
                .andExpect(jsonPath("$.data.items[0].lineTotal").value("8.50"))
                .andExpect(jsonPath("$.data.items[1].unitPrice").value("3.50"))
                .andExpect(jsonPath("$.data.total").value("12.00"))
                .andExpect(jsonPath("$.data.payment.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.payment.receiptNumber").isString())
                .andExpect(jsonPath("$.data.canRetryPayment").value(false)));
        String orderId = order.get("orderId").asText();

        mvc.perform(get("/api/orders/" + orderId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderId").value(orderId))
                .andExpect(jsonPath("$.data.payment.receiptNumber").value(order.at("/payment/receiptNumber").asText()));
        mvc.perform(get("/api/orders").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].orderId").value(orderId));

        checkout(token, "web-1", "tok_visa").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderId").value(orderId));            // same key: same order
        mvc.perform(post("/api/orders/" + orderId + "/payment").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"cardToken\":\"tok_visa\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.message").value(org.hamcrest.Matchers.containsString("already been paid")));
    }

    @Test
    void declineThenRetryAndPendingProtectionOverHttp() throws Exception {
        String token = customerWithCart();
        String orderId = data(checkout(token, "web-d", "tok_decline")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("AWAITING_PAYMENT"))
                .andExpect(jsonPath("$.data.payment.status").value("FAILED"))
                .andExpect(jsonPath("$.data.canRetryPayment").value(true))).get("orderId").asText();
        mvc.perform(post("/api/orders/" + orderId + "/payment").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"cardToken\":\"tok_visa\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PAID"));

        String other = customerWithCart();
        String pendingId = data(checkout(other, "web-p", "tok_error")
                .andExpect(jsonPath("$.data.status").value("PAYMENT_PENDING"))
                .andExpect(jsonPath("$.data.canRetryPayment").value(false))).get("orderId").asText();
        mvc.perform(post("/api/orders/" + pendingId + "/payment").header("Authorization", "Bearer " + other)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"cardToken\":\"tok_visa\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void validationErrorsAndTheIdempotencyKeyComesOnlyFromTheHeader() throws Exception {
        String token = customerWithCart();
        checkout(token, null, "tok_visa").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message").value(org.hamcrest.Matchers.containsString("Idempotency-Key")));
        mvc.perform(post("/api/checkout").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardToken\":\"tok_visa\",\"idempotencyKey\":\"from-body\"}"))
                .andExpect(status().isBadRequest());                                 // a body value is ignored
        checkout(token, "web-v", "4111111111111111").andExpect(status().isBadRequest());
        checkout(token, "web-v", "tok_visa").andExpect(status().isOk());
        checkout(token, "web-v2", "tok_visa").andExpect(status().isConflict())      // the cart was checked out
                .andExpect(jsonPath("$.error.message").value("The cart is empty"));
    }

    @Test
    void onlyTheOwnerCanSeeOrPayAnOrder() throws Exception {
        String ann = customerWithCart();
        String orderId = data(checkout(ann, "own-1", "tok_decline")).get("orderId").asText();
        String bob = customerWithCart();

        mvc.perform(get("/api/orders/" + orderId).header("Authorization", "Bearer " + bob))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/orders/" + orderId + "/payment").header("Authorization", "Bearer " + bob)
                .contentType(MediaType.APPLICATION_JSON).content("{\"cardToken\":\"tok_visa\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/orders").header("Authorization", "Bearer " + bob))
                .andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get("/api/orders/" + orderId)).andExpect(status().isUnauthorized());
        String staff = sessions.createSession(new AuthenticatedPrincipal(UUID.randomUUID(), "m@example.com",
                Set.of(Role.MANAGER))).getToken();
        mvc.perform(get("/api/orders").header("Authorization", "Bearer " + staff)).andExpect(status().isForbidden());
        mvc.perform(get("/api/orders/not-a-uuid").header("Authorization", "Bearer " + ann))
                .andExpect(status().isBadRequest());
        assertEquals("AWAITING_PAYMENT", data(mvc.perform(get("/api/orders/" + orderId)
                .header("Authorization", "Bearer " + ann))).get("status").asText(), "Bob's attempt changed nothing");
    }
}

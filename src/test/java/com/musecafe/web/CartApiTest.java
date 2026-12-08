package com.musecafe.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.musecafe.account.service.AccountService;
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

/** The cart endpoints over HTTP, against the isolated in-memory test database. */
@SpringBootTest
@AutoConfigureMockMvc
class CartApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AccountService accountService;

    @Autowired
    private MenuService menuService;

    @Autowired
    private SessionManager sessions;

    private UUID latte;
    private UUID muffin;

    @BeforeEach
    void menu() {
        UUID category = menuService.createCategory("Cart test " + UUID.randomUUID(), null, 50, null);
        latte = menuService.addMenuItem(category, "Latte", null, Money.of(new BigDecimal("4.25")), null);
        muffin = menuService.addMenuItem(category, "Muffin", null, Money.of(new BigDecimal("3.5")), null);
    }

    /** Registers a customer and returns a session token for them. */
    private String customerToken() {
        UUID accountId = accountService.registerCustomer("cart-" + UUID.randomUUID() + "@example.com", "pw-12345",
                "Ann", "Lee", null);
        return sessions.createSession(new AuthenticatedPrincipal(accountId, "x@example.com", Set.of(Role.CUSTOMER)))
                .getToken();
    }

    private UUID customerIdOf(String token) {
        return accountService.getAccountSummary(sessions.findValidSession(token).orElseThrow().getAccountId())
                .getCustomerId();
    }

    private ResultActions addItem(String token, String body) throws Exception {
        return mvc.perform(post("/api/cart/items").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void fullCartJourneyWithCurrentPricesAsExactStrings() throws Exception {
        String token = customerToken();
        mvc.perform(get("/api/cart").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cartId").doesNotExist())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.subtotal").value("0.00"));

        addItem(token, "{\"menuItemId\":\"" + latte + "\",\"quantity\":2}").andExpect(status().isOk());
        addItem(token, "{\"menuItemId\":\"" + muffin + "\"}").andExpect(status().isOk())   // quantity defaults to 1
                .andExpect(jsonPath("$.data.itemCount").value(3));
        addItem(token, "{\"menuItemId\":\"" + latte + "\",\"quantity\":1}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cartId").isString())
                .andExpect(jsonPath("$.data.items[0].name").value("Latte"))
                .andExpect(jsonPath("$.data.items[0].quantity").value(3))
                .andExpect(jsonPath("$.data.items[0].unitPrice").value("4.25"))
                .andExpect(jsonPath("$.data.items[0].lineTotal").value("12.75"))
                .andExpect(jsonPath("$.data.items[0].orderable").value(true))
                .andExpect(jsonPath("$.data.items[1].unitPrice").value("3.50"))
                .andExpect(jsonPath("$.data.subtotal").value("16.25"))
                .andExpect(jsonPath("$.data.allItemsOrderable").value(true));

        mvc.perform(put("/api/cart/items/" + muffin).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[1].quantity").value(4))
                .andExpect(jsonPath("$.data.subtotal").value("26.75"));
        mvc.perform(put("/api/cart/items/" + muffin).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1));
        mvc.perform(delete("/api/cart/items/" + latte).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty());
        addItem(token, "{\"menuItemId\":\"" + latte + "\",\"quantity\":5}").andExpect(status().isOk());
        mvc.perform(delete("/api/cart").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.itemCount").value(0));
    }

    @Test
    void unavailableItemsAreRejectedOnAddAndFlaggedWhenTheyBecomeUnavailable() throws Exception {
        String token = customerToken();
        addItem(token, "{\"menuItemId\":\"" + latte + "\",\"quantity\":2}").andExpect(status().isOk());
        addItem(token, "{\"menuItemId\":\"" + muffin + "\",\"quantity\":1}").andExpect(status().isOk());
        menuService.setAvailability(muffin, false, null);

        mvc.perform(get("/api/cart").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.data.items[1].orderable").value(false))
                .andExpect(jsonPath("$.data.items[1].lineTotal").value("3.50"))
                .andExpect(jsonPath("$.data.subtotal").value("8.50"))
                .andExpect(jsonPath("$.data.allItemsOrderable").value(false));
        addItem(token, "{\"menuItemId\":\"" + muffin + "\",\"quantity\":1}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.status").value(409));
        addItem(token, "{\"menuItemId\":\"" + UUID.randomUUID() + "\",\"quantity\":1}").andExpect(status().isNotFound());
    }

    @Test
    void invalidInputIsRejected() throws Exception {
        String token = customerToken();
        addItem(token, "{\"menuItemId\":\"" + latte + "\",\"quantity\":0}").andExpect(status().isBadRequest());
        addItem(token, "{\"menuItemId\":\"" + latte + "\",\"quantity\":100}").andExpect(status().isBadRequest());
        addItem(token, "{\"menuItemId\":\"" + latte + "\",\"quantity\":\"two\"}").andExpect(status().isBadRequest());
        addItem(token, "{\"menuItemId\":\"" + latte + "\",\"quantity\":1.5}").andExpect(status().isBadRequest());
        addItem(token, "{\"quantity\":1}").andExpect(status().isBadRequest());
        addItem(token, "{\"menuItemId\":\"not-a-uuid\"}").andExpect(status().isBadRequest());
        mvc.perform(put("/api/cart/items/not-a-uuid").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/cart/items/" + latte).header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());                     // quantity required
        mvc.perform(delete("/api/cart/items/" + latte).header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
    }

    @Test
    void onlySignedInCustomersHaveACartAndTheCustomerAlwaysComesFromTheSession() throws Exception {
        mvc.perform(get("/api/cart")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/cart/items").contentType(MediaType.APPLICATION_JSON)
                .content("{\"menuItemId\":\"" + latte + "\"}")).andExpect(status().isUnauthorized());

        String staff = sessions.createSession(new AuthenticatedPrincipal(UUID.randomUUID(), "m@example.com",
                Set.of(Role.MANAGER))).getToken();
        mvc.perform(get("/api/cart").header("Authorization", "Bearer " + staff)).andExpect(status().isForbidden());

        String ann = customerToken();
        String bob = customerToken();
        UUID bobCustomerId = customerIdOf(bob);
        addItem(bob, "{\"menuItemId\":\"" + muffin + "\",\"quantity\":1}").andExpect(status().isOk());

        // Ann tries to address Bob's cart: the customerId / cartId she sends are ignored.
        addItem(ann, "{\"menuItemId\":\"" + latte + "\",\"quantity\":7,\"customerId\":\"" + bobCustomerId + "\"}")
                .andExpect(status().isOk());
        mvc.perform(get("/api/cart?customerId=" + bobCustomerId).header("Authorization", "Bearer " + ann))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].name").value("Latte"))
                .andExpect(jsonPath("$.data.items[0].quantity").value(7));
        mvc.perform(delete("/api/cart?customerId=" + bobCustomerId).header("Authorization", "Bearer " + ann))
                .andExpect(status().isOk());
        mvc.perform(get("/api/cart").header("Authorization", "Bearer " + bob))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].name").value("Muffin"))
                .andExpect(jsonPath("$.data.items[0].quantity").value(1));
        assertEquals(bobCustomerId, customerIdOf(bob));
    }
}

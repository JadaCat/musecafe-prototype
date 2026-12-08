package com.musecafe.cart.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.cart.CartTestFixture;
import com.musecafe.common.Money;
import com.musecafe.common.NotFoundException;
import com.musecafe.common.ValidationException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** {@link CartServiceImpl} on the real cart, menu and account modules and one private database. */
class CartServicePersistenceTest {

    private final CartTestFixture fx = new CartTestFixture();
    private final CartService carts = fx.cartService;

    @AfterEach
    void tearDown() {
        fx.close();
    }

    private static Money money(String amount) {
        return Money.of(new BigDecimal(amount));
    }

    @Test
    void addingCreatesTheCartMergesQuantitiesAndPricesAtTheCurrentMenuPrice() {
        UUID customer = fx.customer();
        UUID latte = fx.menuItem("Latte", "4.25");
        UUID muffin = fx.menuItem("Muffin", "3.50");

        CartView empty = carts.getCart(customer);
        assertNull(empty.cartId());
        assertTrue(fx.carts.findAll().isEmpty(), "viewing a cart never creates one");

        carts.addItem(customer, latte, 2);
        carts.addItem(customer, muffin, 1);
        CartView cart = carts.addItem(customer, latte, 1);

        assertEquals(List.of("Latte", "Muffin"), cart.items().stream().map(CartView.Line::name).toList());
        CartView.Line latteLine = cart.items().get(0);
        assertEquals(3, latteLine.quantity());
        assertEquals(money("4.25"), latteLine.unitPrice());
        assertEquals(money("12.75"), latteLine.lineTotal());
        assertEquals("Coffee", latteLine.categoryName());
        assertEquals(4, cart.itemCount());
        assertEquals(money("16.25"), cart.subtotal());
        assertTrue(cart.allItemsOrderable());

        fx.menu.updatePrice(latte, money("4.60"), null);
        CartView repriced = carts.getCart(customer);
        assertEquals(money("4.60"), repriced.items().get(0).unitPrice(), "the cart always shows the current price");
        assertEquals(money("17.30"), repriced.subtotal());
        assertEquals(cart.cartId(), repriced.cartId());
        assertEquals(1, fx.carts.findAll().size());
    }

    @Test
    void unknownUnavailableAndRetiredItemsCannotBeAdded() {
        UUID customer = fx.customer();
        UUID paused = fx.menuItem("Eggnog", "5.00");
        UUID retired = fx.menuItem("Pumpkin Pie", "4.00");
        fx.menu.setAvailability(paused, false, null);
        fx.menu.retireMenuItem(retired, null);

        assertThrows(NotFoundException.class, () -> carts.addItem(customer, UUID.randomUUID(), 1));
        assertThrows(IllegalStateException.class, () -> carts.addItem(customer, paused, 1));
        assertThrows(IllegalStateException.class, () -> carts.addItem(customer, retired, 1));
        assertTrue(fx.carts.findAll().isEmpty(), "nothing was written");
    }

    @Test
    void anItemThatBecomesUnavailableIsShownNotOrderableAndCanOnlyBeLoweredOrRemoved() {
        UUID customer = fx.customer();
        UUID latte = fx.menuItem("Latte", "4.25");
        UUID muffin = fx.menuItem("Muffin", "3.50");
        carts.addItem(customer, latte, 2);
        carts.addItem(customer, muffin, 3);
        fx.menu.setAvailability(muffin, false, null);

        CartView cart = carts.getCart(customer);
        CartView.Line muffinLine = cart.items().get(1);
        assertFalse(muffinLine.orderable());
        assertEquals(money("10.50"), muffinLine.lineTotal(), "still shown at its current price");
        assertEquals(money("8.50"), cart.subtotal(), "only orderable lines count towards the subtotal");
        assertFalse(cart.allItemsOrderable());
        assertEquals(5, cart.itemCount());

        assertThrows(IllegalStateException.class, () -> carts.setItemQuantity(customer, muffin, 4), "cannot raise");
        assertThrows(IllegalStateException.class, () -> carts.addItem(customer, muffin, 1), "cannot add more");
        assertEquals(1, carts.setItemQuantity(customer, muffin, 1).items().get(1).quantity(), "can lower");
        assertTrue(carts.removeItem(customer, muffin).allItemsOrderable(), "can remove");

        fx.menu.retireMenuItem(latte, null);
        assertFalse(carts.getCart(customer).items().get(0).orderable(), "retired items are flagged the same way");
        assertTrue(carts.setItemQuantity(customer, latte, 0).items().isEmpty(), "quantity 0 removes the line");
    }

    @Test
    void quantityRulesAndMissingLines() {
        UUID customer = fx.customer();
        UUID latte = fx.menuItem("Latte", "4.25");
        assertThrows(ValidationException.class, () -> carts.addItem(customer, latte, 0), "0 only when updating");
        assertThrows(ValidationException.class, () -> carts.addItem(customer, latte, 100));
        assertThrows(NotFoundException.class, () -> carts.setItemQuantity(customer, latte, 1), "no cart yet");
        assertThrows(NotFoundException.class, () -> carts.removeItem(customer, latte));

        carts.addItem(customer, latte, 98);
        assertThrows(ValidationException.class, () -> carts.addItem(customer, latte, 2), "merged 100 is too many");
        assertEquals(99, carts.addItem(customer, latte, 1).items().get(0).quantity());
        assertThrows(ValidationException.class, () -> carts.setItemQuantity(customer, latte, 100));
        assertThrows(ValidationException.class, () -> carts.setItemQuantity(customer, latte, -1));
        assertThrows(NotFoundException.class, () -> carts.setItemQuantity(customer, fx.menuItem("Mocha", "4.95"), 2));
    }

    @Test
    void clearingEmptiesTheCartAndCustomersNeverShareCarts() {
        UUID ann = fx.customer();
        UUID bob = fx.customer();
        UUID latte = fx.menuItem("Latte", "4.25");
        carts.addItem(ann, latte, 2);
        carts.addItem(bob, latte, 5);

        CartView cleared = carts.clear(ann);
        assertTrue(cleared.items().isEmpty());
        assertEquals(Money.zero(), cleared.subtotal());
        assertEquals(5, carts.getCart(bob).itemCount(), "the other customer's cart is untouched");
        assertNull(carts.clear(fx.customer()).cartId(), "clearing without a cart is a no-op");
        assertEquals(2, fx.carts.findAll().size());
        assertFalse(fx.db.transactionManager().isTransactionActive());
    }
}

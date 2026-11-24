package com.musecafe.cart.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.common.NotFoundException;
import com.musecafe.common.ValidationException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Cart rules: merging, the 1–99 quantity range, 0 to remove, order of lines, only an open cart changes. */
class CartTest {

    private final UUID latte = UUID.randomUUID();
    private final UUID muffin = UUID.randomUUID();

    @Test
    void addingMergesQuantitiesAndKeepsTheOrderOfFirstAddition() {
        Cart cart = new Cart(UUID.randomUUID());
        assertTrue(cart.isEmpty());
        cart.addItem(latte, 2);
        cart.addItem(muffin, 1);
        cart.addItem(latte, 3);

        assertEquals(List.of(latte, muffin), cart.getItems().stream().map(CartItem::getMenuItemId).toList());
        assertEquals(5, cart.findItem(latte).orElseThrow().getQuantity());
        assertEquals(6, cart.getItemCount());
        assertTrue(cart.isOpen());
    }

    @Test
    void quantitiesMustStayWithinOneToNinetyNine() {
        Cart cart = new Cart(UUID.randomUUID());
        assertThrows(ValidationException.class, () -> cart.addItem(latte, 0));
        assertThrows(ValidationException.class, () -> cart.addItem(latte, -1));
        assertThrows(ValidationException.class, () -> cart.addItem(latte, 100));
        cart.addItem(latte, 99);
        assertThrows(ValidationException.class, () -> cart.addItem(latte, 1), "a merge may not exceed 99");
        assertEquals(99, cart.findItem(latte).orElseThrow().getQuantity(), "a rejected merge changes nothing");

        assertThrows(ValidationException.class, () -> cart.setQuantity(latte, 100));
        assertThrows(ValidationException.class, () -> cart.setQuantity(latte, -1));
        cart.setQuantity(latte, 1);
        assertEquals(1, cart.findItem(latte).orElseThrow().getQuantity());
    }

    @Test
    void zeroRemovesALineAndMissingLinesAreNotFound() {
        Cart cart = new Cart(UUID.randomUUID());
        cart.addItem(latte, 2);
        cart.addItem(muffin, 1);
        cart.setQuantity(latte, 0);
        assertFalse(cart.findItem(latte).isPresent());
        assertThrows(NotFoundException.class, () -> cart.setQuantity(latte, 1), "only existing lines can be set");
        assertThrows(NotFoundException.class, () -> cart.removeItem(latte));
        cart.removeItem(muffin);
        assertTrue(cart.isEmpty());

        cart.addItem(latte, 4);
        cart.clear();
        assertTrue(cart.isEmpty());
        assertEquals(0, cart.getItemCount());
    }

    @Test
    void checkingOutClosesTheCartForGood() {
        Cart cart = new Cart(UUID.randomUUID());
        assertThrows(IllegalStateException.class, cart::markCheckedOut, "an empty cart cannot be checked out");
        cart.addItem(latte, 2);
        cart.markCheckedOut();
        assertEquals(CartStatus.CHECKED_OUT, cart.getStatus());
        assertFalse(cart.isOpen());
        assertThrows(IllegalStateException.class, () -> cart.addItem(muffin, 1));
        assertThrows(IllegalStateException.class, cart::markCheckedOut);
        assertEquals(2, cart.getItemCount(), "its lines are kept");
    }

    @Test
    void reconstructionOrdersLinesAndACheckedOutCartCannotChange() {
        LocalDateTime t0 = LocalDateTime.of(2026, 5, 1, 10, 0);
        UUID id = UUID.randomUUID();
        Cart cart = new Cart(id, UUID.randomUUID(), CartStatus.CHECKED_OUT,
                List.of(new CartItem(muffin, 1, t0.plusMinutes(1)), new CartItem(latte, 2, t0)), t0, t0.plusMinutes(1));

        assertEquals(id, cart.getId());
        assertEquals(List.of(latte, muffin), cart.getItems().stream().map(CartItem::getMenuItemId).toList());
        assertThrows(IllegalStateException.class, () -> cart.addItem(latte, 1));
        assertThrows(IllegalStateException.class, () -> cart.setQuantity(latte, 1));
        assertThrows(IllegalStateException.class, () -> cart.removeItem(latte));
        assertThrows(IllegalStateException.class, cart::clear);

        assertThrows(ValidationException.class, () -> new Cart(UUID.randomUUID(), UUID.randomUUID(), CartStatus.OPEN,
                List.of(new CartItem(latte, 1, t0), new CartItem(latte, 2, t0)), t0, t0), "duplicate lines");
        assertThrows(ValidationException.class, () -> new CartItem(latte, 0, t0));
    }
}

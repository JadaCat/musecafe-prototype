package com.musecafe.menu.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.common.Money;
import com.musecafe.common.ValidationException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Persistence reconstruction keeps the stored state exactly and still enforces the domain rules. */
class MenuReconstructionTest {

    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 1, 2, 3, 4, 5, 123_456_789);
    private static final LocalDateTime UPDATED = LocalDateTime.of(2026, 2, 3, 4, 5, 6, 987_654_321);

    @Test
    void categoryKeepsIdentityStateAndTimestamps() {
        UUID id = UUID.randomUUID();
        MenuCategory category = new MenuCategory(id, " Coffee ", "Hot drinks", 3, false, CREATED, UPDATED);

        assertEquals(id, category.getId());
        assertEquals("Coffee", category.getName());
        assertEquals("Hot drinks", category.getDescription());
        assertEquals(3, category.getDisplayOrder());
        assertFalse(category.isActive());
        assertEquals(CREATED, category.getCreatedAt());
        assertEquals(UPDATED, category.getUpdatedAt());
        assertThrows(ValidationException.class, () -> new MenuCategory(id, " ", null, 1, true, CREATED, UPDATED));
    }

    @Test
    void itemKeepsIdentityPriceFlagsAndTimestamps() {
        UUID id = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        MenuItem item = new MenuItem(id, categoryId, "Flat White", "Microfoam", Money.of(new BigDecimal("4.75")),
                false, true, CREATED, UPDATED);

        assertEquals(id, item.getId());
        assertEquals(categoryId, item.getCategoryId());
        assertEquals("Flat White", item.getName());
        assertEquals(new BigDecimal("4.75"), item.getPrice().getAmount());
        assertFalse(item.isAvailable());
        assertTrue(item.isActive());
        assertFalse(item.isOrderable());
        assertEquals(CREATED, item.getCreatedAt());
        assertEquals(UPDATED, item.getUpdatedAt());
    }

    @Test
    void itemReconstructionEnforcesTheDomainRules() {
        UUID id = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        Money price = Money.of(new BigDecimal("3.00"));
        assertThrows(ValidationException.class,
                () -> new MenuItem(id, categoryId, "", null, price, true, true, CREATED, UPDATED));
        assertThrows(ValidationException.class,
                () -> new MenuItem(id, categoryId, "Free", null, Money.zero(), true, true, CREATED, UPDATED));
        assertThrows(ValidationException.class,
                () -> new MenuItem(id, categoryId, "Retired", null, price, true, false, CREATED, UPDATED),
                "a retired item can never be available");
        new MenuItem(id, categoryId, "Retired", null, price, false, false, CREATED, UPDATED);
    }
}

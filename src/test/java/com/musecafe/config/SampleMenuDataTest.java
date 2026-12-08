package com.musecafe.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.common.Money;
import com.musecafe.menu.repository.jdbc.JdbcMenuCategoryRepository;
import com.musecafe.menu.repository.jdbc.JdbcMenuItemRepository;
import com.musecafe.menu.service.MenuItemSummary;
import com.musecafe.menu.service.MenuServiceImpl;
import com.musecafe.middleware.audit.AuditEntry;
import com.musecafe.middleware.audit.AuditLogger;
import com.musecafe.support.TestDatabase;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The development sample menu, run directly against a private test database (never through a test context). */
class SampleMenuDataTest {

    private final TestDatabase db = new TestDatabase();
    private final AtomicInteger auditCalls = new AtomicInteger();
    private volatile boolean failAudit;
    private final AuditLogger audit = new AuditLogger() {
        @Override
        public void record(AuditEntry entry) {
            if (failAudit && auditCalls.incrementAndGet() > 5) {
                throw new IllegalStateException("simulated failure part-way through seeding");
            }
        }

        @Override
        public List<AuditEntry> findByTarget(String targetType, UUID targetId) {
            return List.of();
        }
    };
    private final JdbcMenuCategoryRepository categories = new JdbcMenuCategoryRepository(db.executor());
    private final MenuServiceImpl menu = new MenuServiceImpl(categories, new JdbcMenuItemRepository(db.executor()),
            db.transactionManager(), audit);
    private final SampleMenuData sample = new SampleMenuData(menu, categories, db.transactionManager());

    @AfterEach
    void tearDown() {
        db.transactionManager().rollbackActiveTransaction();
        db.close();
    }

    @Test
    void seedsTheSampleMenuOnceWithTheUnavailableItemHidden() {
        assertTrue(sample.seed());

        List<MenuItemSummary> orderable = menu.listOrderableItems();
        long sampleItems = SampleMenuData.MENU.stream().mapToLong(c -> c.items().size()).sum();
        long availableItems = SampleMenuData.MENU.stream()
                .flatMap(c -> c.items().stream()).filter(SampleMenuData.SampleItem::available).count();
        assertEquals(13, sampleItems);
        assertEquals(12, availableItems, "one sample item is deliberately unavailable");
        assertEquals(availableItems, orderable.size());
        assertEquals(4, categories.findAll().size());
        assertEquals("Cappuccino", orderable.get(0).getName(), "Coffee is the first category, items sorted by name");
        assertEquals("Coffee", orderable.get(0).getCategoryName());
        assertTrue(orderable.stream().noneMatch(i -> i.getName().equals("Pumpkin Spice Latte")));
        assertEquals(Money.of(new BigDecimal("4.50")),
                orderable.stream().filter(i -> i.getName().equals("Cappuccino")).findFirst().orElseThrow().getPrice());

        assertFalse(sample.seed(), "a restart never duplicates the sample menu");
        assertEquals(4, categories.findAll().size());
        assertEquals(availableItems, menu.listOrderableItems().size());
    }

    @Test
    void existingMenuDataIsNeverTouched() {
        UUID own = menu.createCategory("Our Own Menu", null, 1, null);
        assertFalse(sample.seed());
        assertEquals(1, categories.findAll().size());
        assertEquals(own, categories.findAll().get(0).getId());
    }

    @Test
    void aFailurePartWayLeavesNothingBehind() {
        failAudit = true;
        assertThrows(IllegalStateException.class, sample::seed);
        assertTrue(categories.findAll().isEmpty(), "the whole sample menu is one transaction");
        assertFalse(db.transactionManager().isTransactionActive());
    }
}

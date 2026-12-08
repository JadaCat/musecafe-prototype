package com.musecafe.config;

import com.musecafe.common.Money;
import com.musecafe.menu.repository.MenuCategoryRepository;
import com.musecafe.menu.service.MenuService;
import com.musecafe.middleware.transaction.Transaction;
import com.musecafe.middleware.transaction.TransactionManager;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Logger;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;

/**
 * Development-only sample menu (Milestone 2 P2) for demonstrating the customer journey.
 * <p>
 * Runs at start-up only when {@code musecafe.sample-data.enabled=true} (set in the main application.properties and
 * overridden to {@code false} for every automated test in src/test/resources/config/application.properties).
 * It writes through the real {@link MenuService} (validated and audited like any other change) inside ONE
 * transaction, and only if the menu has no categories yet: a restart never duplicates the data, existing menu data is
 * never changed, and a failure part-way leaves nothing behind.
 */
public class SampleMenuData implements ApplicationRunner {

    private static final Logger LOGGER = Logger.getLogger(SampleMenuData.class.getName());

    /** One sample item. {@code available == false} demonstrates an item hidden from the menu. */
    record SampleItem(String name, String description, String price, boolean available) {
    }

    /** One sample category with its items, in display order. */
    record SampleCategory(String name, String description, List<SampleItem> items) {
    }

    static final List<SampleCategory> MENU = List.of(
            new SampleCategory("Coffee", "Espresso-based drinks and brews", List.of(
                    new SampleItem("Espresso", "A double shot of our house blend", "3.00", true),
                    new SampleItem("Cappuccino", "Espresso with steamed milk and foam", "4.50", true),
                    new SampleItem("Flat White", "Espresso with velvety microfoam", "4.75", true),
                    new SampleItem("Cold Brew", "Steeped for 18 hours, served over ice", "4.25", true))),
            new SampleCategory("Tea & Other Drinks", "Tea, matcha and chocolate", List.of(
                    new SampleItem("Matcha Latte", "Ceremonial-grade matcha with oat milk", "5.00", true),
                    new SampleItem("Chai Latte", "Spiced black tea with steamed milk", "4.75", true),
                    new SampleItem("Hot Chocolate", "Dark chocolate and steamed milk", "4.00", true),
                    new SampleItem("Pumpkin Spice Latte", "Seasonal - currently unavailable", "5.25", false))),
            new SampleCategory("Bakery", "Baked fresh every morning", List.of(
                    new SampleItem("Butter Croissant", "Flaky, all-butter pastry", "3.50", true),
                    new SampleItem("Blueberry Muffin", "With a crumble topping", "3.25", true),
                    new SampleItem("Almond Biscotti", "Twice-baked, perfect with coffee", "2.50", true))),
            new SampleCategory("Light Bites", "Something more substantial", List.of(
                    new SampleItem("Avocado Toast", "Sourdough, avocado, chilli flakes", "8.50", true),
                    new SampleItem("Caprese Panini", "Mozzarella, tomato and basil pesto", "9.25", true))));

    private final MenuService menuService;
    private final MenuCategoryRepository categoryRepository;
    private final TransactionManager transactionManager;

    public SampleMenuData(MenuService menuService, MenuCategoryRepository categoryRepository,
                          TransactionManager transactionManager) {
        this.menuService = Objects.requireNonNull(menuService, "menuService");
        this.categoryRepository = Objects.requireNonNull(categoryRepository, "categoryRepository");
        this.transactionManager = Objects.requireNonNull(transactionManager, "transactionManager");
    }

    @Override
    public void run(ApplicationArguments args) {
        if (seed()) {
            LOGGER.info("Sample menu loaded (development data; disable with musecafe.sample-data.enabled=false)");
        } else {
            LOGGER.info("Menu already has data; sample menu not loaded");
        }
    }

    /** @return true if the sample menu was written, false if the menu already had categories */
    boolean seed() {
        Transaction transaction = transactionManager.begin();   // the service calls below join this transaction
        try {
            if (!categoryRepository.findAll().isEmpty()) {
                transactionManager.commit(transaction);
                return false;
            }
            int displayOrder = 1;
            for (SampleCategory category : MENU) {
                UUID categoryId = menuService.createCategory(category.name(), category.description(), displayOrder++, null);
                for (SampleItem item : category.items()) {
                    UUID itemId = menuService.addMenuItem(categoryId, item.name(), item.description(),
                            Money.of(new BigDecimal(item.price())), null);
                    if (!item.available()) {
                        menuService.setAvailability(itemId, false, null);
                    }
                }
            }
            transactionManager.commit(transaction);
            return true;
        } catch (RuntimeException | Error e) {
            try {
                transactionManager.rollback(transaction);
            } catch (RuntimeException rollbackFailure) {
                e.addSuppressed(rollbackFailure);
            }
            throw e;
        }
    }
}

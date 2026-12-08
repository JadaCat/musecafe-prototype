package com.musecafe.cart;

import com.musecafe.account.repository.jdbc.JdbcUserAccountRepository;
import com.musecafe.account.service.AccountServiceImpl;
import com.musecafe.cart.repository.jdbc.JdbcCartRepository;
import com.musecafe.cart.service.CartServiceImpl;
import com.musecafe.common.Money;
import com.musecafe.menu.repository.jdbc.JdbcMenuCategoryRepository;
import com.musecafe.menu.repository.jdbc.JdbcMenuItemRepository;
import com.musecafe.menu.service.MenuServiceImpl;
import com.musecafe.middleware.audit.AuditEntry;
import com.musecafe.middleware.audit.AuditLogger;
import com.musecafe.middleware.security.PasswordHasher;
import com.musecafe.middleware.security.SessionManager;
import com.musecafe.support.TestDatabase;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/** Real account, menu and cart modules on one private in-memory database, for cart tests. */
public final class CartTestFixture {

    public static final AuditLogger NO_AUDIT = new AuditLogger() {
        @Override
        public void record(AuditEntry entry) {
        }

        @Override
        public List<AuditEntry> findByTarget(String targetType, UUID targetId) {
            return List.of();
        }
    };

    /** A trivial hasher: these tests are about carts, not passwords (PBKDF2 would only slow them down). */
    public static final PasswordHasher PLAIN = new PasswordHasher() {
        @Override
        public String hash(String rawPassword) {
            return "plain:" + rawPassword;
        }

        @Override
        public boolean matches(String rawPassword, String hashedPassword) {
            return hashedPassword.equals("plain:" + rawPassword);
        }
    };

    public final TestDatabase db = new TestDatabase();
    public final JdbcCartRepository carts = new JdbcCartRepository(db.executor());
    public final AccountServiceImpl accounts = new AccountServiceImpl(new JdbcUserAccountRepository(db.executor()),
            PLAIN, new SessionManager(Duration.ofMinutes(5)), db.transactionManager(), NO_AUDIT);
    public final MenuServiceImpl menu = new MenuServiceImpl(new JdbcMenuCategoryRepository(db.executor()),
            new JdbcMenuItemRepository(db.executor()), db.transactionManager(), NO_AUDIT);
    public final CartServiceImpl cartService = new CartServiceImpl(carts, menu, db.transactionManager());
    private final UUID category = menu.createCategory("Coffee", null, 1, null);

    /** Registers a customer and returns the customer id (the profile id). */
    public UUID customer() {
        UUID accountId = accounts.registerCustomer("c-" + UUID.randomUUID() + "@example.com", "pw", "Ann", "Lee", null);
        return accounts.getAccountSummary(accountId).getCustomerId();
    }

    public UUID menuItem(String name, String price) {
        return menu.addMenuItem(category, name, null, Money.of(new BigDecimal(price)), null);
    }

    public void close() {
        db.transactionManager().rollbackActiveTransaction();
        db.close();
    }
}

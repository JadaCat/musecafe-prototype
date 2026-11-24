package com.musecafe.menu.repository.jdbc;

import com.musecafe.common.Money;
import com.musecafe.menu.model.MenuItem;
import com.musecafe.menu.repository.MenuItemRepository;
import com.musecafe.middleware.transaction.TransactionalJdbcExecutor;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * JDBC implementation of {@link MenuItemRepository} (Milestone 2 P2; resolves PH-08 for menu items).
 * Table: MENU_ITEMS (see schema.sql); prices are stored as {@code DECIMAL(10,2)}.
 * <p>
 * Every statement runs through {@link TransactionalJdbcExecutor}, on the caller's transaction when there is one.
 * Each find builds a fresh object from the stored state. Inside a caller's transaction {@link #findById} locks the
 * row ({@code FOR UPDATE}), so two concurrent read-modify-save sequences on one item (for example two price changes)
 * are serialised instead of overwriting each other.
 * <p>
 * {@link #findOrderable()} returns exactly the items for which {@link MenuItem#isOrderable()} is true (available and
 * active), ordered as the menu is shown: category display order, category name, item name, id.
 */
public class JdbcMenuItemRepository implements MenuItemRepository {

    private static final String COLUMNS =
            "ID, CATEGORY_ID, NAME, DESCRIPTION, PRICE, AVAILABLE, ACTIVE, CREATED_AT, UPDATED_AT";
    private static final String ITEM_COLUMNS =
            "I.ID, I.CATEGORY_ID, I.NAME, I.DESCRIPTION, I.PRICE, I.AVAILABLE, I.ACTIVE, I.CREATED_AT, I.UPDATED_AT";
    private static final String MENU_FROM =
            " FROM MENU_ITEMS I JOIN MENU_CATEGORIES C ON C.ID = I.CATEGORY_ID";
    private static final String MENU_SORT = " ORDER BY C.DISPLAY_ORDER, C.NAME, I.NAME, I.ID";

    private final TransactionalJdbcExecutor jdbc;

    public JdbcMenuItemRepository(TransactionalJdbcExecutor jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /** Inserts a new item or updates the stored one. Returns the same instance. */
    @Override
    public MenuItem save(MenuItem item) {
        Objects.requireNonNull(item, "item");
        return jdbc.execute(connection -> {
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE MENU_ITEMS SET CATEGORY_ID = ?, NAME = ?, DESCRIPTION = ?, PRICE = ?, AVAILABLE = ?, "
                            + "ACTIVE = ?, UPDATED_AT = ? WHERE ID = ?")) {
                update.setObject(1, item.getCategoryId());
                update.setString(2, item.getName());
                update.setString(3, item.getDescription());
                update.setBigDecimal(4, item.getPrice().getAmount());
                update.setBoolean(5, item.isAvailable());
                update.setBoolean(6, item.isActive());
                update.setObject(7, item.getUpdatedAt());
                update.setObject(8, item.getId());
                if (update.executeUpdate() == 1) {
                    return item;
                }
            }
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO MENU_ITEMS (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                insert.setObject(1, item.getId());
                insert.setObject(2, item.getCategoryId());
                insert.setString(3, item.getName());
                insert.setString(4, item.getDescription());
                insert.setBigDecimal(5, item.getPrice().getAmount());
                insert.setBoolean(6, item.isAvailable());
                insert.setBoolean(7, item.isActive());
                insert.setObject(8, item.getCreatedAt());
                insert.setObject(9, item.getUpdatedAt());
                insert.executeUpdate();
            }
            return item;
        });
    }

    @Override
    public Optional<MenuItem> findById(UUID id) {
        if (id == null) {
            return Optional.empty();
        }
        boolean lock = jdbc.isTransactionActive();
        return jdbc.execute(connection -> query(connection,
                "SELECT " + COLUMNS + " FROM MENU_ITEMS WHERE ID = ?" + (lock ? " FOR UPDATE" : ""), id)
                .stream().findFirst());
    }

    /** Every item, including unavailable and retired ones, in menu order. */
    @Override
    public List<MenuItem> findAll() {
        return jdbc.execute(connection -> query(connection, "SELECT " + ITEM_COLUMNS + MENU_FROM + MENU_SORT, null));
    }

    @Override
    public List<MenuItem> findOrderable() {
        return jdbc.execute(connection -> query(connection,
                "SELECT " + ITEM_COLUMNS + MENU_FROM + " WHERE I.AVAILABLE = TRUE AND I.ACTIVE = TRUE" + MENU_SORT,
                null));
    }

    @Override
    public boolean existsById(UUID id) {
        if (id == null) {
            return false;
        }
        return jdbc.execute(connection -> {
            try (PreparedStatement ps = connection.prepareStatement("SELECT 1 FROM MENU_ITEMS WHERE ID = ?")) {
                ps.setObject(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }

    private static List<MenuItem> query(Connection connection, String sql, Object parameter) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            if (parameter != null) {
                ps.setObject(1, parameter);
            }
            try (ResultSet rs = ps.executeQuery()) {
                List<MenuItem> items = new ArrayList<>();
                while (rs.next()) {
                    items.add(new MenuItem(
                            rs.getObject("ID", UUID.class),
                            rs.getObject("CATEGORY_ID", UUID.class),
                            rs.getString("NAME"),
                            rs.getString("DESCRIPTION"),
                            Money.of(rs.getBigDecimal("PRICE")),
                            rs.getBoolean("AVAILABLE"),
                            rs.getBoolean("ACTIVE"),
                            rs.getObject("CREATED_AT", LocalDateTime.class),
                            rs.getObject("UPDATED_AT", LocalDateTime.class)));
                }
                return items;
            }
        }
    }
}

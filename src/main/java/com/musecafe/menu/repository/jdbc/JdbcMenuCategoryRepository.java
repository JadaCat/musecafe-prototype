package com.musecafe.menu.repository.jdbc;

import com.musecafe.menu.model.MenuCategory;
import com.musecafe.menu.repository.MenuCategoryRepository;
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
 * JDBC implementation of {@link MenuCategoryRepository} (Milestone 2 P2; resolves PH-08 for menu categories).
 * Table: MENU_CATEGORIES (see schema.sql).
 * <p>
 * Every statement runs through {@link TransactionalJdbcExecutor}, on the caller's transaction when there is one.
 * Each find builds a fresh object from the stored state. Inside a caller's transaction {@link #findById} locks the
 * row ({@code FOR UPDATE}), so read-modify-save sequences on one category are serialised.
 * Lists are ordered by display order, then name, then id.
 */
public class JdbcMenuCategoryRepository implements MenuCategoryRepository {

    private static final String COLUMNS = "ID, NAME, DESCRIPTION, DISPLAY_ORDER, ACTIVE, CREATED_AT, UPDATED_AT";
    private static final String ORDER = " ORDER BY DISPLAY_ORDER, NAME, ID";

    private final TransactionalJdbcExecutor jdbc;

    public JdbcMenuCategoryRepository(TransactionalJdbcExecutor jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /** Inserts a new category or updates the stored one. Returns the same instance. */
    @Override
    public MenuCategory save(MenuCategory category) {
        Objects.requireNonNull(category, "category");
        return jdbc.execute(connection -> {
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE MENU_CATEGORIES SET NAME = ?, DESCRIPTION = ?, DISPLAY_ORDER = ?, ACTIVE = ?, UPDATED_AT = ? "
                            + "WHERE ID = ?")) {
                update.setString(1, category.getName());
                update.setString(2, category.getDescription());
                update.setInt(3, category.getDisplayOrder());
                update.setBoolean(4, category.isActive());
                update.setObject(5, category.getUpdatedAt());
                update.setObject(6, category.getId());
                if (update.executeUpdate() == 1) {
                    return category;
                }
            }
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO MENU_CATEGORIES (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                insert.setObject(1, category.getId());
                insert.setString(2, category.getName());
                insert.setString(3, category.getDescription());
                insert.setInt(4, category.getDisplayOrder());
                insert.setBoolean(5, category.isActive());
                insert.setObject(6, category.getCreatedAt());
                insert.setObject(7, category.getUpdatedAt());
                insert.executeUpdate();
            }
            return category;
        });
    }

    @Override
    public Optional<MenuCategory> findById(UUID id) {
        if (id == null) {
            return Optional.empty();
        }
        boolean lock = jdbc.isTransactionActive();
        return jdbc.execute(connection -> {
            List<MenuCategory> found = query(connection,
                    "SELECT " + COLUMNS + " FROM MENU_CATEGORIES WHERE ID = ?" + (lock ? " FOR UPDATE" : ""), id);
            return found.stream().findFirst();
        });
    }

    @Override
    public List<MenuCategory> findAll() {
        return jdbc.execute(connection -> query(connection, "SELECT " + COLUMNS + " FROM MENU_CATEGORIES" + ORDER, null));
    }

    @Override
    public List<MenuCategory> findActive() {
        return jdbc.execute(connection ->
                query(connection, "SELECT " + COLUMNS + " FROM MENU_CATEGORIES WHERE ACTIVE = TRUE" + ORDER, null));
    }

    @Override
    public boolean existsById(UUID id) {
        if (id == null) {
            return false;
        }
        return jdbc.execute(connection -> {
            try (PreparedStatement ps = connection.prepareStatement("SELECT 1 FROM MENU_CATEGORIES WHERE ID = ?")) {
                ps.setObject(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }

    private static List<MenuCategory> query(Connection connection, String sql, Object parameter) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            if (parameter != null) {
                ps.setObject(1, parameter);
            }
            try (ResultSet rs = ps.executeQuery()) {
                List<MenuCategory> categories = new ArrayList<>();
                while (rs.next()) {
                    categories.add(new MenuCategory(
                            rs.getObject("ID", UUID.class),
                            rs.getString("NAME"),
                            rs.getString("DESCRIPTION"),
                            rs.getInt("DISPLAY_ORDER"),
                            rs.getBoolean("ACTIVE"),
                            rs.getObject("CREATED_AT", LocalDateTime.class),
                            rs.getObject("UPDATED_AT", LocalDateTime.class)));
                }
                return categories;
            }
        }
    }
}

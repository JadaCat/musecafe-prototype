package com.musecafe.cart.repository.jdbc;

import com.musecafe.cart.model.Cart;
import com.musecafe.cart.model.CartItem;
import com.musecafe.cart.model.CartStatus;
import com.musecafe.cart.repository.CartConflictException;
import com.musecafe.cart.repository.CartRepository;
import com.musecafe.middleware.transaction.TransactionalJdbcExecutor;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * JDBC implementation of {@link CartRepository} (Milestone 2 P3). Tables: CARTS, CART_ITEMS (see schema.sql).
 * <p>
 * Every statement runs through {@link TransactionalJdbcExecutor}, on the caller's transaction when there is one, and
 * every find builds a fresh object. Inside a caller's transaction {@code findOpenByCustomer} and {@code findById} lock
 * the cart row, so concurrent changes to one cart are applied one after the other. {@code save} replaces the cart's
 * lines with the object's lines; that is safe because the caller holds the cart row lock while it modifies the cart.
 * A second OPEN cart for a customer is rejected by the database and reported as {@link CartConflictException}.
 */
public class JdbcCartRepository implements CartRepository {

    private static final String COLUMNS = "ID, CUSTOMER_ID, STATUS, CREATED_AT, UPDATED_AT";
    private static final String SQLSTATE_UNIQUE_VIOLATION = "23505";

    private final TransactionalJdbcExecutor jdbc;

    public JdbcCartRepository(TransactionalJdbcExecutor jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Inserts or updates the cart and replaces its lines. Returns the same instance.
     *
     * @throws CartConflictException if the customer already has another OPEN cart
     */
    @Override
    public Cart save(Cart cart) {
        Objects.requireNonNull(cart, "cart");
        return jdbc.execute(connection -> {
            try {
                upsertCart(connection, cart);
            } catch (SQLException e) {
                if (SQLSTATE_UNIQUE_VIOLATION.equals(e.getSQLState()) && e.getMessage() != null
                        && e.getMessage().toUpperCase(Locale.ROOT).contains("UK_CARTS_ONE_OPEN_PER_CUSTOMER")) {
                    throw new CartConflictException("Customer " + cart.getCustomerId() + " already has an open cart");
                }
                throw e;
            }
            try (PreparedStatement delete = connection.prepareStatement("DELETE FROM CART_ITEMS WHERE CART_ID = ?")) {
                delete.setObject(1, cart.getId());
                delete.executeUpdate();
            }
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO CART_ITEMS (CART_ID, MENU_ITEM_ID, QUANTITY, ADDED_AT) VALUES (?, ?, ?, ?)")) {
                for (CartItem item : cart.getItems()) {
                    insert.setObject(1, cart.getId());
                    insert.setObject(2, item.getMenuItemId());
                    insert.setInt(3, item.getQuantity());
                    insert.setObject(4, item.getAddedAt());
                    insert.addBatch();
                }
                insert.executeBatch();
            }
            return cart;
        });
    }

    private static void upsertCart(Connection connection, Cart cart) throws SQLException {
        try (PreparedStatement update = connection.prepareStatement(
                "UPDATE CARTS SET STATUS = ?, UPDATED_AT = ? WHERE ID = ?")) {
            update.setString(1, cart.getStatus().name());
            update.setObject(2, cart.getUpdatedAt());
            update.setObject(3, cart.getId());
            if (update.executeUpdate() == 1) {
                return;
            }
        }
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO CARTS (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?)")) {
            insert.setObject(1, cart.getId());
            insert.setObject(2, cart.getCustomerId());
            insert.setString(3, cart.getStatus().name());
            insert.setObject(4, cart.getCreatedAt());
            insert.setObject(5, cart.getUpdatedAt());
            insert.executeUpdate();
        }
    }

    @Override
    public Optional<Cart> findOpenByCustomer(UUID customerId) {
        if (customerId == null) {
            return Optional.empty();
        }
        boolean lock = jdbc.isTransactionActive();
        return jdbc.execute(connection ->
                query(connection, "CUSTOMER_ID = ? AND STATUS = 'OPEN'", lock, customerId).stream().findFirst());
    }

    @Override
    public Optional<Cart> findById(UUID id) {
        if (id == null) {
            return Optional.empty();
        }
        boolean lock = jdbc.isTransactionActive();
        return jdbc.execute(connection -> query(connection, "ID = ?", lock, id).stream().findFirst());
    }

    @Override
    public List<Cart> findAll() {
        return jdbc.execute(connection -> query(connection, null, false));
    }

    @Override
    public boolean existsById(UUID id) {
        if (id == null) {
            return false;
        }
        return jdbc.execute(connection -> {
            try (PreparedStatement ps = connection.prepareStatement("SELECT 1 FROM CARTS WHERE ID = ?")) {
                ps.setObject(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }

    /** Carts matching {@code where} (null for all), oldest first, with their lines; {@code forUpdate} locks the rows. */
    private static List<Cart> query(Connection connection, String where, boolean forUpdate, Object... parameters)
            throws SQLException {
        String filter = where == null ? "" : " WHERE " + where;
        record Row(UUID id, UUID customerId, CartStatus status, LocalDateTime createdAt, LocalDateTime updatedAt) {
        }
        List<Row> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement("SELECT " + COLUMNS + " FROM CARTS" + filter
                + " ORDER BY CREATED_AT, ID" + (forUpdate ? " FOR UPDATE" : ""))) {
            bind(ps, parameters);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new Row(rs.getObject("ID", UUID.class), rs.getObject("CUSTOMER_ID", UUID.class),
                            CartStatus.valueOf(rs.getString("STATUS")), rs.getObject("CREATED_AT", LocalDateTime.class),
                            rs.getObject("UPDATED_AT", LocalDateTime.class)));
                }
            }
        }
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<CartItem>> items = new HashMap<>();
        try (PreparedStatement ps = connection.prepareStatement("SELECT CART_ID, MENU_ITEM_ID, QUANTITY, ADDED_AT "
                + "FROM CART_ITEMS WHERE CART_ID IN (SELECT ID FROM CARTS" + filter + ")")) {
            bind(ps, parameters);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.computeIfAbsent(rs.getObject("CART_ID", UUID.class), k -> new ArrayList<>())
                            .add(new CartItem(rs.getObject("MENU_ITEM_ID", UUID.class), rs.getInt("QUANTITY"),
                                    rs.getObject("ADDED_AT", LocalDateTime.class)));
                }
            }
        }
        List<Cart> carts = new ArrayList<>(rows.size());
        for (Row row : rows) {
            carts.add(new Cart(row.id(), row.customerId(), row.status(), items.getOrDefault(row.id(), List.of()),
                    row.createdAt(), row.updatedAt()));
        }
        return carts;
    }

    private static void bind(PreparedStatement ps, Object... parameters) throws SQLException {
        for (int i = 0; i < parameters.length; i++) {
            ps.setObject(i + 1, parameters[i]);
        }
    }
}

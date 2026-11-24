package com.musecafe.order.repository.jdbc;

import com.musecafe.common.Money;
import com.musecafe.middleware.transaction.TransactionalJdbcExecutor;
import com.musecafe.order.model.Order;
import com.musecafe.order.model.OrderItem;
import com.musecafe.order.model.OrderStatus;
import com.musecafe.order.repository.OrderConflictException;
import com.musecafe.order.repository.OrderRepository;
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
 * JDBC implementation of {@link OrderRepository} (Milestone 2 P5). Tables: ORDERS, ORDER_ITEMS (see schema.sql).
 * <p>
 * Every statement runs through {@link TransactionalJdbcExecutor}, on the caller's transaction when there is one; each
 * find builds a fresh object. Inside a caller's transaction {@link #findById} locks the order row. {@link #save}
 * inserts a new order with its lines, or, for a stored order, updates only its payment status, conditionally on the
 * stored status read under the row lock: a PAID order is never changed back and never re-pointed at another payment.
 */
public class JdbcOrderRepository implements OrderRepository {

    private static final String COLUMNS = "ID, ORDER_NUMBER, CUSTOMER_ID, CART_ID, IDEMPOTENCY_KEY, STATUS, SUBTOTAL, "
            + "TOTAL, PAYMENT_ID, PAID_AT, CREATED_AT, UPDATED_AT";
    private static final String SQLSTATE_UNIQUE_VIOLATION = "23505";

    private final TransactionalJdbcExecutor jdbc;

    public JdbcOrderRepository(TransactionalJdbcExecutor jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * @throws OrderConflictException if an order already exists for the customer and key or for the cart, or if a
     *                                stale copy would change the stored payment status
     */
    @Override
    public Order save(Order order) {
        Objects.requireNonNull(order, "order");
        return jdbc.execute(connection -> {
            Optional<Stored> stored = lockStored(connection, order.getId());
            if (stored.isEmpty()) {
                try {
                    insert(connection, order);
                } catch (SQLException e) {
                    throw translate(e, order);
                }
                return order;
            }
            Stored s = stored.get();
            if (s.status() == OrderStatus.PAID
                    && (order.getStatus() != OrderStatus.PAID || !s.paymentId().equals(order.getPaymentId()))) {
                throw new OrderConflictException("Order " + order.getOrderNumber() + " is already paid; reload it");
            }
            try (PreparedStatement ps = connection.prepareStatement("UPDATE ORDERS SET STATUS = ?, PAYMENT_ID = ?, "
                    + "PAID_AT = ?, UPDATED_AT = ? WHERE ID = ? AND STATUS = ?")) {
                ps.setString(1, order.getStatus().name());
                ps.setObject(2, order.getPaymentId());
                ps.setObject(3, order.getPaidAt());
                ps.setObject(4, order.getUpdatedAt());
                ps.setObject(5, order.getId());
                ps.setString(6, s.status().name());
                if (ps.executeUpdate() != 1) {
                    throw new OrderConflictException("Order " + order.getOrderNumber() + " was changed concurrently");
                }
            }
            return order;
        });
    }

    private record Stored(OrderStatus status, UUID paymentId) {
    }

    private static Optional<Stored> lockStored(Connection connection, UUID id) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT STATUS, PAYMENT_ID FROM ORDERS WHERE ID = ? FOR UPDATE")) {
            ps.setObject(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next()
                        ? Optional.of(new Stored(OrderStatus.valueOf(rs.getString(1)), rs.getObject(2, UUID.class)))
                        : Optional.empty();
            }
        }
    }

    private static void insert(Connection connection, Order order) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO ORDERS (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setObject(1, order.getId());
            ps.setString(2, order.getOrderNumber());
            ps.setObject(3, order.getCustomerId());
            ps.setObject(4, order.getCartId());
            ps.setString(5, order.getIdempotencyKey());
            ps.setString(6, order.getStatus().name());
            ps.setBigDecimal(7, order.getSubtotal().getAmount());
            ps.setBigDecimal(8, order.getTotal().getAmount());
            ps.setObject(9, order.getPaymentId());
            ps.setObject(10, order.getPaidAt());
            ps.setObject(11, order.getCreatedAt());
            ps.setObject(12, order.getUpdatedAt());
            ps.executeUpdate();
        }
        try (PreparedStatement ps = connection.prepareStatement("INSERT INTO ORDER_ITEMS (ORDER_ID, LINE_NUMBER, "
                + "MENU_ITEM_ID, ITEM_NAME, UNIT_PRICE, QUANTITY, LINE_TOTAL) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            for (OrderItem item : order.getItems()) {
                ps.setObject(1, order.getId());
                ps.setInt(2, item.getLineNumber());
                ps.setObject(3, item.getMenuItemId());
                ps.setString(4, item.getName());
                ps.setBigDecimal(5, item.getUnitPrice().getAmount());
                ps.setInt(6, item.getQuantity());
                ps.setBigDecimal(7, item.getLineTotal().getAmount());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private static RuntimeException translate(SQLException e, Order order) throws SQLException {
        if (SQLSTATE_UNIQUE_VIOLATION.equals(e.getSQLState()) && e.getMessage() != null) {
            String message = e.getMessage().toUpperCase(Locale.ROOT);
            if (message.contains("UK_ORDERS_IDEMPOTENCY")) {
                return new OrderConflictException("An order already exists for this Idempotency-Key");
            }
            if (message.contains("UK_ORDERS_CART")) {
                return new OrderConflictException("An order was already placed from cart " + order.getCartId());
            }
        }
        throw e;
    }

    @Override
    public Optional<Order> findById(UUID id) {
        if (id == null) {
            return Optional.empty();
        }
        boolean lock = jdbc.isTransactionActive();
        return jdbc.execute(connection -> query(connection, "ID = ?", lock, id).stream().findFirst());
    }

    @Override
    public Optional<Order> findByCustomerAndIdempotencyKey(UUID customerId, String idempotencyKey) {
        return jdbc.execute(connection -> query(connection, "CUSTOMER_ID = ? AND IDEMPOTENCY_KEY = ?", false,
                customerId, idempotencyKey).stream().findFirst());
    }

    @Override
    public List<Order> findByCustomer(UUID customerId) {
        return jdbc.execute(connection -> query(connection, "CUSTOMER_ID = ?", false, customerId));
    }

    /** Every order, newest first. */
    @Override
    public List<Order> findAll() {
        return jdbc.execute(connection -> query(connection, null, false));
    }

    @Override
    public boolean existsById(UUID id) {
        if (id == null) {
            return false;
        }
        return jdbc.execute(connection -> {
            try (PreparedStatement ps = connection.prepareStatement("SELECT 1 FROM ORDERS WHERE ID = ?")) {
                ps.setObject(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }

    /** Orders matching {@code where} (null for all), newest first, with their lines; {@code forUpdate} locks the rows. */
    private static List<Order> query(Connection connection, String where, boolean forUpdate, Object... parameters)
            throws SQLException {
        String filter = where == null ? "" : " WHERE " + where;
        record Row(UUID id, String number, UUID customerId, UUID cartId, String key, OrderStatus status, Money subtotal,
                   Money total, UUID paymentId, LocalDateTime paidAt, LocalDateTime createdAt, LocalDateTime updatedAt) {
        }
        List<Row> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement("SELECT " + COLUMNS + " FROM ORDERS" + filter
                + " ORDER BY CREATED_AT DESC, ID" + (forUpdate ? " FOR UPDATE" : ""))) {
            bind(ps, parameters);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new Row(rs.getObject("ID", UUID.class), rs.getString("ORDER_NUMBER"),
                            rs.getObject("CUSTOMER_ID", UUID.class), rs.getObject("CART_ID", UUID.class),
                            rs.getString("IDEMPOTENCY_KEY"), OrderStatus.valueOf(rs.getString("STATUS")),
                            Money.of(rs.getBigDecimal("SUBTOTAL")), Money.of(rs.getBigDecimal("TOTAL")),
                            rs.getObject("PAYMENT_ID", UUID.class), rs.getObject("PAID_AT", LocalDateTime.class),
                            rs.getObject("CREATED_AT", LocalDateTime.class),
                            rs.getObject("UPDATED_AT", LocalDateTime.class)));
                }
            }
        }
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<OrderItem>> items = new HashMap<>();
        try (PreparedStatement ps = connection.prepareStatement("SELECT ORDER_ID, LINE_NUMBER, MENU_ITEM_ID, "
                + "ITEM_NAME, UNIT_PRICE, QUANTITY, LINE_TOTAL FROM ORDER_ITEMS WHERE ORDER_ID IN (SELECT ID FROM ORDERS"
                + filter + ")")) {
            bind(ps, parameters);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.computeIfAbsent(rs.getObject("ORDER_ID", UUID.class), k -> new ArrayList<>())
                            .add(new OrderItem(rs.getInt("LINE_NUMBER"), rs.getObject("MENU_ITEM_ID", UUID.class),
                                    rs.getString("ITEM_NAME"), Money.of(rs.getBigDecimal("UNIT_PRICE")),
                                    rs.getInt("QUANTITY"), Money.of(rs.getBigDecimal("LINE_TOTAL"))));
                }
            }
        }
        List<Order> orders = new ArrayList<>(rows.size());
        for (Row r : rows) {
            orders.add(new Order(r.id(), r.number(), r.customerId(), r.cartId(), r.key(),
                    items.getOrDefault(r.id(), List.of()), r.subtotal(), r.total(), r.status(), r.paymentId(),
                    r.paidAt(), r.createdAt(), r.updatedAt()));
        }
        return orders;
    }

    private static void bind(PreparedStatement ps, Object... parameters) throws SQLException {
        for (int i = 0; i < parameters.length; i++) {
            ps.setObject(i + 1, parameters[i]);
        }
    }
}

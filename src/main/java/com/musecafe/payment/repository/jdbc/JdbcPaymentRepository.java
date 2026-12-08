package com.musecafe.payment.repository.jdbc;

import com.musecafe.common.Money;
import com.musecafe.common.PayableType;
import com.musecafe.middleware.transaction.TransactionalJdbcExecutor;
import com.musecafe.payment.model.CardPayment;
import com.musecafe.payment.model.CounterPayment;
import com.musecafe.payment.model.Payment;
import com.musecafe.payment.model.PaymentMethodType;
import com.musecafe.payment.model.PaymentStatus;
import com.musecafe.payment.model.Receipt;
import com.musecafe.payment.model.Refund;
import com.musecafe.payment.model.RefundStatus;
import com.musecafe.payment.repository.PaymentConflictException;
import com.musecafe.payment.repository.PaymentRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * JDBC implementation of {@link PaymentRepository} (Milestone 2 P4; resolves PH-08 for payments and PH-14).
 * Tables: PAYMENTS (card and counter payments, with the receipt) and REFUNDS (see schema.sql).
 * <p>
 * <b>Transactions and locking.</b> Every statement runs through {@link TransactionalJdbcExecutor}, on the caller's
 * transaction when there is one. Each find builds a fresh object. Inside a caller's transaction {@link #findById}
 * locks the payment row ({@code FOR UPDATE}), so every read-modify-save on one payment is serialised: two refund
 * requests cannot together exceed the amount, and a processor outcome and a manual resolution cannot both apply.
 * <p>
 * <b>Conditional save (PH-14).</b> {@link #save} re-reads the stored status under the row lock and accepts only a
 * transition the lifecycle allows (PENDING → COMPLETED | FAILED | VOIDED; COMPLETED → PARTIALLY_REFUNDED → REFUNDED,
 * or no status change); the update itself is conditional on that stored status. The stored success time and receipt
 * number never change once set. Refunds are inserted if absent and move to PROCESSED or REJECTED only from REQUESTED.
 * Anything else means the object is stale: a {@link PaymentConflictException} is thrown, nothing is overwritten and
 * the caller's transaction is rolled back, so the service can reload.
 * <p>
 * <b>Uniqueness (PH-14).</b> The database allows at most one <em>active</em> payment per payable (PENDING, or ever
 * successful), which covers one open attempt, one successful payment and no new attempt next to a successful one;
 * receipt numbers are unique. A violation, for example from two concurrent attempts that both passed the service's
 * logical check, is reported as a {@link PaymentConflictException} before the processor is ever called.
 */
public class JdbcPaymentRepository implements PaymentRepository {

    private static final String COLUMNS = "ID, PAYABLE_ID, PAYABLE_TYPE, METHOD_TYPE, AMOUNT, DESCRIPTION, STATUS, "
            + "STATUS_REASON, COMPLETED_AT, PROCESSOR_REFERENCE, PROCESSOR_MESSAGE, CONFIRMED_BY_ACCOUNT_ID, "
            + "CONFIRMED_AT, RECEIPT_NUMBER, RECEIPT_ISSUED_AT, CREATED_AT, UPDATED_AT";
    private static final String REFUND_COLUMNS = "ID, PAYMENT_ID, AMOUNT, REASON, STATUS, REQUESTED_BY_ACCOUNT_ID, "
            + "PROCESSED_BY_ACCOUNT_ID, PROCESSED_AT, PROCESSOR_REFERENCE, CREATED_AT, UPDATED_AT";
    private static final String ORDER = " ORDER BY CREATED_AT, ID";
    private static final String SQLSTATE_UNIQUE_VIOLATION = "23505";

    /** Allowed stored → new status changes (a save without a status change is always allowed). */
    private static final Map<PaymentStatus, Set<PaymentStatus>> TRANSITIONS = Map.of(
            PaymentStatus.PENDING, EnumSet.of(PaymentStatus.COMPLETED, PaymentStatus.FAILED, PaymentStatus.VOIDED),
            PaymentStatus.COMPLETED, EnumSet.of(PaymentStatus.PARTIALLY_REFUNDED, PaymentStatus.REFUNDED),
            PaymentStatus.PARTIALLY_REFUNDED, EnumSet.of(PaymentStatus.REFUNDED),
            PaymentStatus.FAILED, EnumSet.noneOf(PaymentStatus.class),
            PaymentStatus.VOIDED, EnumSet.noneOf(PaymentStatus.class),
            PaymentStatus.REFUNDED, EnumSet.noneOf(PaymentStatus.class));

    private final TransactionalJdbcExecutor jdbc;

    public JdbcPaymentRepository(TransactionalJdbcExecutor jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    // ------------------------------------------------------------------ writes

    /**
     * Inserts a new payment (with its refunds) or applies the changes of a loaded one, conditionally (see class
     * comment). Returns the same instance.
     *
     * @throws PaymentConflictException if the object is stale or a uniqueness rule would be broken
     */
    @Override
    public Payment save(Payment payment) {
        Objects.requireNonNull(payment, "payment");
        return jdbc.execute(connection -> {
            try {
                Optional<StoredRow> stored = lockStoredRow(connection, payment.getId());
                if (stored.isEmpty()) {
                    insertPayment(connection, payment);
                    for (Refund refund : payment.getRefunds()) {
                        insertRefund(connection, payment.getId(), refund);
                    }
                    return payment;
                }
                requireNotStale(payment, stored.get());
                saveRefunds(connection, payment);
                updatePayment(connection, payment, stored.get().status());
                return payment;
            } catch (SQLException e) {
                throw translate(e, payment, connection);
            }
        });
    }

    /** The stored status, success time and receipt number, read under the row lock. */
    private record StoredRow(PaymentStatus status, LocalDateTime completedAt, String receiptNumber) {
    }

    private static Optional<StoredRow> lockStoredRow(Connection connection, UUID id) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT STATUS, COMPLETED_AT, RECEIPT_NUMBER FROM PAYMENTS WHERE ID = ? FOR UPDATE")) {
            ps.setObject(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new StoredRow(PaymentStatus.valueOf(rs.getString(1)),
                        rs.getObject(2, LocalDateTime.class), rs.getString(3)));
            }
        }
    }

    private static void requireNotStale(Payment payment, StoredRow stored) {
        PaymentStatus attempted = payment.getStatus();
        if (attempted != stored.status() && !TRANSITIONS.get(stored.status()).contains(attempted)) {
            throw conflict(payment, "stored status " + stored.status() + ", attempted " + attempted);
        }
        if (stored.completedAt() != null && !stored.completedAt().equals(payment.getCompletedAt())) {
            throw conflict(payment, "its successful outcome was already recorded");
        }
        String receiptNumber = payment.getReceipt().map(Receipt::getReceiptNumber).orElse(null);
        if (stored.receiptNumber() != null && !stored.receiptNumber().equals(receiptNumber)) {
            throw conflict(payment, "a receipt was already issued");
        }
    }

    private static PaymentConflictException conflict(Payment payment, String detail) {
        return new PaymentConflictException("Payment " + payment.getId()
                + " was changed by another request (" + detail + "); reload and retry");
    }

    private static void insertPayment(Connection connection, Payment payment) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO PAYMENTS (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setObject(1, payment.getId());
            ps.setObject(2, payment.getPayableId());
            ps.setString(3, payment.getPayableType().name());
            ps.setString(4, payment.getMethodType().name());
            ps.setBigDecimal(5, payment.getAmount().getAmount());
            ps.setString(6, payment.getDescription());
            setMutableColumns(ps, payment, 7);
            ps.setObject(16, payment.getCreatedAt());
            ps.setObject(17, payment.getUpdatedAt());
            ps.executeUpdate();
        }
    }

    private static void updatePayment(Connection connection, Payment payment, PaymentStatus storedStatus)
            throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE PAYMENTS SET STATUS = ?, STATUS_REASON = ?, COMPLETED_AT = ?, PROCESSOR_REFERENCE = ?, "
                        + "PROCESSOR_MESSAGE = ?, CONFIRMED_BY_ACCOUNT_ID = ?, CONFIRMED_AT = ?, RECEIPT_NUMBER = ?, "
                        + "RECEIPT_ISSUED_AT = ?, UPDATED_AT = ? WHERE ID = ? AND STATUS = ?")) {
            setMutableColumns(ps, payment, 1);
            ps.setObject(10, payment.getUpdatedAt());
            ps.setObject(11, payment.getId());
            ps.setString(12, storedStatus.name());
            if (ps.executeUpdate() != 1) {                  // cannot happen under the row lock; never overwrite
                throw conflict(payment, "stored status is no longer " + storedStatus);
            }
        }
    }

    /** Sets STATUS … RECEIPT_ISSUED_AT (9 columns) starting at {@code first}. */
    private static void setMutableColumns(PreparedStatement ps, Payment payment, int first) throws SQLException {
        String processorReference = null;
        String processorMessage = null;
        UUID confirmedBy = null;
        LocalDateTime confirmedAt = null;
        if (payment instanceof CardPayment card) {
            processorReference = card.getProcessorReference();
            processorMessage = card.getProcessorMessage();
        } else if (payment instanceof CounterPayment counter) {
            confirmedBy = counter.getConfirmedByAccountId();
            confirmedAt = counter.getConfirmedAt();
        }
        Optional<Receipt> receipt = payment.getReceipt();
        ps.setString(first, payment.getStatus().name());
        ps.setString(first + 1, payment.getStatusReason());
        ps.setObject(first + 2, payment.getCompletedAt());
        ps.setString(first + 3, processorReference);
        ps.setString(first + 4, processorMessage);
        ps.setObject(first + 5, confirmedBy);
        ps.setObject(first + 6, confirmedAt);
        ps.setString(first + 7, receipt.map(Receipt::getReceiptNumber).orElse(null));
        ps.setObject(first + 8, receipt.map(Receipt::getIssuedAt).orElse(null));
    }

    private static void saveRefunds(Connection connection, Payment payment) throws SQLException {
        Map<UUID, RefundStatus> stored = new HashMap<>();
        try (PreparedStatement ps = connection.prepareStatement("SELECT ID, STATUS FROM REFUNDS WHERE PAYMENT_ID = ?")) {
            ps.setObject(1, payment.getId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    stored.put(rs.getObject(1, UUID.class), RefundStatus.valueOf(rs.getString(2)));
                }
            }
        }
        Set<UUID> inObject = new HashSet<>();
        for (Refund refund : payment.getRefunds()) {
            inObject.add(refund.getId());
            RefundStatus storedStatus = stored.get(refund.getId());
            if (storedStatus == null) {
                insertRefund(connection, payment.getId(), refund);
            } else if (storedStatus != refund.getStatus()) {
                if (storedStatus != RefundStatus.REQUESTED || refund.getStatus() == RefundStatus.REQUESTED) {
                    throw conflict(payment, "refund " + refund.getId() + " is already " + storedStatus);
                }
                completeRefund(connection, payment, refund);
            }
        }
        if (!inObject.containsAll(stored.keySet())) {
            throw conflict(payment, "it has refunds this copy does not know about");
        }
    }

    private static void insertRefund(Connection connection, UUID paymentId, Refund refund) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO REFUNDS (" + REFUND_COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setObject(1, refund.getId());
            ps.setObject(2, paymentId);
            ps.setBigDecimal(3, refund.getAmount().getAmount());
            ps.setString(4, refund.getReason());
            ps.setString(5, refund.getStatus().name());
            ps.setObject(6, refund.getRequestedByAccountId());
            ps.setObject(7, refund.getProcessedByAccountId());
            ps.setObject(8, refund.getProcessedAt());
            ps.setString(9, refund.getProcessorReference());
            ps.setObject(10, refund.getCreatedAt());
            ps.setObject(11, refund.getUpdatedAt());
            ps.executeUpdate();
        }
    }

    /** REQUESTED → PROCESSED or REJECTED, conditional on the stored status still being REQUESTED. */
    private static void completeRefund(Connection connection, Payment payment, Refund refund) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE REFUNDS SET STATUS = ?, PROCESSED_BY_ACCOUNT_ID = ?, PROCESSED_AT = ?, PROCESSOR_REFERENCE = ?, "
                        + "UPDATED_AT = ? WHERE ID = ? AND PAYMENT_ID = ? AND STATUS = 'REQUESTED'")) {
            ps.setString(1, refund.getStatus().name());
            ps.setObject(2, refund.getProcessedByAccountId());
            ps.setObject(3, refund.getProcessedAt());
            ps.setString(4, refund.getProcessorReference());
            ps.setObject(5, refund.getUpdatedAt());
            ps.setObject(6, refund.getId());
            ps.setObject(7, payment.getId());
            if (ps.executeUpdate() != 1) {
                throw conflict(payment, "refund " + refund.getId() + " is no longer REQUESTED");
            }
        }
    }

    private static RuntimeException translate(SQLException e, Payment payment, Connection connection)
            throws SQLException {
        if (SQLSTATE_UNIQUE_VIOLATION.equals(e.getSQLState())) {
            String message = e.getMessage() == null ? "" : e.getMessage().toUpperCase(Locale.ROOT);
            String payable = payment.getPayableType() + " " + payment.getPayableId();
            // One active payment per payable (also matches the two narrower constraints of the first P4 schema).
            if (message.contains("UK_PAYMENTS_ONE_ACTIVE_PER_PAYABLE") || message.contains("UK_PAYMENTS_OPEN_PER_PAYABLE")
                    || message.contains("UK_PAYMENTS_SUCCESS_PER_PAYABLE")) {
                return new PaymentConflictException(payable
                        + (hasOtherSuccessfulPayment(connection, payment) ? " has already been paid"
                                                                          : " already has an open payment"));
            }
            if (message.contains("UK_PAYMENTS_RECEIPT_NUMBER")) {
                return new PaymentConflictException("Receipt number already used; retry to issue a new one");
            }
        }
        throw e;                                         // the executor reports other SQL failures
    }

    private static boolean hasOtherSuccessfulPayment(Connection connection, Payment payment) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT 1 FROM PAYMENTS WHERE PAYABLE_ID = ? "
                + "AND PAYABLE_TYPE = ? AND COMPLETED_AT IS NOT NULL AND ID <> ?")) {
            ps.setObject(1, payment.getPayableId());
            ps.setString(2, payment.getPayableType().name());
            ps.setObject(3, payment.getId());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    // ------------------------------------------------------------------ reads

    @Override
    public Optional<Payment> findById(UUID id) {
        if (id == null) {
            return Optional.empty();
        }
        boolean lock = jdbc.isTransactionActive();
        return jdbc.execute(connection -> query(connection, "ID = ?", lock, id)
                .stream().findFirst());
    }

    @Override
    public List<Payment> findAll() {
        return jdbc.execute(connection -> query(connection, null, false));
    }

    @Override
    public boolean existsById(UUID id) {
        if (id == null) {
            return false;
        }
        return jdbc.execute(connection -> {
            try (PreparedStatement ps = connection.prepareStatement("SELECT 1 FROM PAYMENTS WHERE ID = ?")) {
                ps.setObject(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }

    @Override
    public List<Payment> findByPayable(UUID payableId, PayableType payableType) {
        return jdbc.execute(connection ->
                query(connection, "PAYABLE_ID = ? AND PAYABLE_TYPE = ?", false, payableId, payableType.name()));
    }

    @Override
    public Optional<Payment> findOpenByPayable(UUID payableId, PayableType payableType) {
        return jdbc.execute(connection -> query(connection,
                "PAYABLE_ID = ? AND PAYABLE_TYPE = ? AND STATUS = 'PENDING'", false, payableId, payableType.name())
                .stream().findFirst());
    }

    @Override
    public Optional<Payment> findSuccessfulByPayable(UUID payableId, PayableType payableType) {
        return jdbc.execute(connection -> query(connection,
                "PAYABLE_ID = ? AND PAYABLE_TYPE = ? AND COMPLETED_AT IS NOT NULL", false, payableId, payableType.name())
                .stream().findFirst());
    }

    /** Payments whose {@code completedAt} is in {@code [from, to)}, whatever their current status. */
    @Override
    public List<Payment> findCompletedBetween(LocalDateTime from, LocalDateTime to) {
        return jdbc.execute(connection -> query(connection, "COMPLETED_AT >= ? AND COMPLETED_AT < ?", false, from, to));
    }

    /** PENDING payments of the method created before {@code olderThan}. */
    @Override
    public List<Payment> findOpenByMethodOlderThan(PaymentMethodType methodType, LocalDateTime olderThan) {
        return jdbc.execute(connection -> query(connection,
                "STATUS = 'PENDING' AND METHOD_TYPE = ? AND CREATED_AT < ?", false, methodType.name(), olderThan));
    }

    // ------------------------------------------------------------------ mapping

    /**
     * Loads the payments matching {@code where} (null for all), oldest first, with their refunds (one query for the
     * payments and one for all their refunds). With {@code forUpdate} the payment rows are locked.
     */
    private static List<Payment> query(Connection connection, String where, boolean forUpdate, Object... parameters)
            throws SQLException {
        String filter = where == null ? "" : " WHERE " + where;

        List<Row> rows = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT " + COLUMNS + " FROM PAYMENTS" + filter + ORDER + (forUpdate ? " FOR UPDATE" : ""))) {
            bind(ps, parameters);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(Row.read(rs));
                }
            }
        }
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<Refund>> refunds = new HashMap<>();
        try (PreparedStatement ps = connection.prepareStatement("SELECT " + REFUND_COLUMNS + " FROM REFUNDS"
                + " WHERE PAYMENT_ID IN (SELECT ID FROM PAYMENTS" + filter + ")")) {
            bind(ps, parameters);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    refunds.computeIfAbsent(rs.getObject("PAYMENT_ID", UUID.class), k -> new ArrayList<>())
                            .add(mapRefund(rs));
                }
            }
        }
        List<Payment> payments = new ArrayList<>(rows.size());
        for (Row row : rows) {
            payments.add(row.toPayment(refunds.getOrDefault(row.id, List.of())));
        }
        return payments;
    }

    private static void bind(PreparedStatement ps, Object... parameters) throws SQLException {
        for (int i = 0; i < parameters.length; i++) {
            ps.setObject(i + 1, parameters[i]);
        }
    }

    /** One PAYMENTS row, read before its refunds are known. */
    private static final class Row {
        UUID id;
        UUID payableId;
        PayableType payableType;
        PaymentMethodType methodType;
        Money amount;
        String description;
        PaymentStatus status;
        String statusReason;
        LocalDateTime completedAt;
        String processorReference;
        String processorMessage;
        UUID confirmedBy;
        LocalDateTime confirmedAt;
        String receiptNumber;
        LocalDateTime receiptIssuedAt;
        LocalDateTime createdAt;
        LocalDateTime updatedAt;

        static Row read(ResultSet rs) throws SQLException {
            Row row = new Row();
            row.id = rs.getObject("ID", UUID.class);
            row.payableId = rs.getObject("PAYABLE_ID", UUID.class);
            row.payableType = PayableType.valueOf(rs.getString("PAYABLE_TYPE"));
            row.methodType = PaymentMethodType.valueOf(rs.getString("METHOD_TYPE"));
            row.amount = Money.of(rs.getBigDecimal("AMOUNT"));
            row.description = rs.getString("DESCRIPTION");
            row.status = PaymentStatus.valueOf(rs.getString("STATUS"));
            row.statusReason = rs.getString("STATUS_REASON");
            row.completedAt = rs.getObject("COMPLETED_AT", LocalDateTime.class);
            row.processorReference = rs.getString("PROCESSOR_REFERENCE");
            row.processorMessage = rs.getString("PROCESSOR_MESSAGE");
            row.confirmedBy = rs.getObject("CONFIRMED_BY_ACCOUNT_ID", UUID.class);
            row.confirmedAt = rs.getObject("CONFIRMED_AT", LocalDateTime.class);
            row.receiptNumber = rs.getString("RECEIPT_NUMBER");
            row.receiptIssuedAt = rs.getObject("RECEIPT_ISSUED_AT", LocalDateTime.class);
            row.createdAt = rs.getObject("CREATED_AT", LocalDateTime.class);
            row.updatedAt = rs.getObject("UPDATED_AT", LocalDateTime.class);
            return row;
        }

        Payment toPayment(List<Refund> refunds) {
            Receipt receipt = receiptNumber == null ? null
                    : new Receipt(receiptNumber, amount, methodType, receiptIssuedAt);
            Payment.StoredState state = new Payment.StoredState(id, payableId, payableType, amount, description,
                    status, statusReason, completedAt, refunds, receipt, createdAt, updatedAt);
            return methodType == PaymentMethodType.CARD
                    ? new CardPayment(state, processorReference, processorMessage)
                    : new CounterPayment(state, confirmedBy, confirmedAt);
        }
    }

    private static Refund mapRefund(ResultSet rs) throws SQLException {
        return new Refund(
                rs.getObject("ID", UUID.class),
                Money.of(rs.getBigDecimal("AMOUNT")),
                rs.getString("REASON"),
                RefundStatus.valueOf(rs.getString("STATUS")),
                rs.getObject("REQUESTED_BY_ACCOUNT_ID", UUID.class),
                rs.getObject("PROCESSED_BY_ACCOUNT_ID", UUID.class),
                rs.getObject("PROCESSED_AT", LocalDateTime.class),
                rs.getString("PROCESSOR_REFERENCE"),
                rs.getObject("CREATED_AT", LocalDateTime.class),
                rs.getObject("UPDATED_AT", LocalDateTime.class));
    }
}

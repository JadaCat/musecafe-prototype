package com.musecafe.order;

import com.musecafe.cart.CartTestFixture;
import com.musecafe.middleware.payment.PaymentProcessor;
import com.musecafe.middleware.payment.ProcessorRequest;
import com.musecafe.middleware.payment.ProcessorResponse;
import com.musecafe.middleware.payment.StubCardPaymentProcessor;
import com.musecafe.middleware.transaction.JdbcTransactionManager;
import com.musecafe.order.repository.OrderRepository;
import com.musecafe.order.repository.jdbc.JdbcOrderRepository;
import com.musecafe.order.service.OrderServiceImpl;
import com.musecafe.payment.repository.jdbc.JdbcPaymentRepository;
import com.musecafe.payment.service.PaymentService;
import com.musecafe.payment.service.PaymentServiceImpl;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/** Real account, menu, cart, payment and order modules on one private in-memory database, for order tests. */
public final class OrderTestFixture {

    /** The stub processor, recording every call and whether a database transaction was active at that moment. */
    public static final class SpyProcessor implements PaymentProcessor {
        private final PaymentProcessor delegate = new StubCardPaymentProcessor();
        private final JdbcTransactionManager transactionManager;
        public final List<String> tokens = new CopyOnWriteArrayList<>();
        public final List<Boolean> transactionActiveDuringCall = new CopyOnWriteArrayList<>();

        SpyProcessor(JdbcTransactionManager transactionManager) {
            this.transactionManager = transactionManager;
        }

        @Override
        public ProcessorResponse authorize(ProcessorRequest request) {
            tokens.add(request.getCardToken());
            transactionActiveDuringCall.add(transactionManager.isTransactionActive());
            return delegate.authorize(request);
        }

        @Override
        public ProcessorResponse refund(UUID refundId, String processorReference, BigDecimal amount) {
            return delegate.refund(refundId, processorReference, amount);
        }
    }

    public final CartTestFixture base = new CartTestFixture();
    public final SpyProcessor processor = new SpyProcessor(base.db.transactionManager());
    public final JdbcPaymentRepository payments = new JdbcPaymentRepository(base.db.executor());
    public final PaymentService paymentService = new PaymentServiceImpl(payments, processor,
            base.db.transactionManager(), CartTestFixture.NO_AUDIT);
    public final JdbcOrderRepository orders = new JdbcOrderRepository(base.db.executor());
    public final OrderServiceImpl orderService = orderService(paymentService, orders);

    /** An order service on the same database with a different payment service or order repository (fault injection). */
    public OrderServiceImpl orderService(PaymentService payment, OrderRepository orderRepository) {
        return new OrderServiceImpl(orderRepository, base.cartService, base.menu, payment, base.db.transactionManager());
    }

    public UUID customer() {
        return base.customer();
    }

    public UUID menuItem(String name, String price) {
        return base.menuItem(name, price);
    }

    public long count(String table) throws SQLException {
        try (Connection connection = base.db.rawConnection();
             PreparedStatement ps = connection.prepareStatement("SELECT COUNT(*) FROM " + table);
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getLong(1);
        }
    }

    public void close() {
        base.close();
    }
}

package com.musecafe.payment.service;

import com.musecafe.common.MetricSummary;
import com.musecafe.common.Money;
import com.musecafe.common.NotFoundException;
import com.musecafe.common.PayableType;
import com.musecafe.common.ValidationException;
import com.musecafe.middleware.audit.AuditAction;
import com.musecafe.middleware.audit.AuditEntry;
import com.musecafe.middleware.audit.AuditLogger;
import com.musecafe.middleware.payment.CardTokens;
import com.musecafe.middleware.payment.PaymentProcessor;
import com.musecafe.middleware.payment.ProcessorRequest;
import com.musecafe.middleware.payment.ProcessorResponse;
import com.musecafe.middleware.transaction.Transaction;
import com.musecafe.middleware.transaction.TransactionManager;
import com.musecafe.payment.model.CardPayment;
import com.musecafe.payment.model.CounterPayment;
import com.musecafe.payment.model.Payment;
import com.musecafe.payment.model.PaymentMethodType;
import com.musecafe.payment.model.PaymentStatus;
import com.musecafe.payment.model.Receipt;
import com.musecafe.payment.model.Refund;
import com.musecafe.payment.model.RefundStatus;
import com.musecafe.payment.repository.PaymentRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * FC-04 service implementation (UML D4).
 * <p><b>Card flow:</b> reject if a transaction is active → Tx-A: check payable, save PENDING, commit →
 * {@code PaymentProcessor.authorize} with no transaction ({@code requestId = paymentId}) → Tx-B: reload, apply response,
 * issue receipt, audit, commit. If the processor call fails, or Tx-B fails, the payment stays PENDING and is resolved
 * later with {@link #resolvePendingCardPayment} (MANAGER).
 * <p><b>Card refund:</b> the refund is persisted REQUESTED first ({@link #requestRefund}); {@link #processRefund} rejects
 * an active transaction, calls {@code refund(refundId, …)} with no transaction, then records PROCESSED (conditional).
 * A retry reuses the same refund ID, so the processor deduplicates it.
 * <p><b>PLACEHOLDER (IC1, PH-08, PH-11, PH-14, PH-15):</b> logic is implemented, but it runs only once repository implementations exist;
 * persistence and atomicity are not guaranteed in the structural phase (see docs/PLACEHOLDERS.md).
 */
public class PaymentServiceImpl implements PaymentService {

    private static final Logger LOGGER = Logger.getLogger(PaymentServiceImpl.class.getName());
    private static final DateTimeFormatter RECEIPT_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final String TARGET = "Payment";

    private final PaymentRepository paymentRepository;
    private final PaymentProcessor paymentProcessor;
    private final TransactionManager transactionManager;
    private final AuditLogger auditLogger;

    public PaymentServiceImpl(PaymentRepository paymentRepository, PaymentProcessor paymentProcessor,
                              TransactionManager transactionManager, AuditLogger auditLogger) {
        this.paymentRepository = Objects.requireNonNull(paymentRepository, "paymentRepository");
        this.paymentProcessor = Objects.requireNonNull(paymentProcessor, "paymentProcessor");
        this.transactionManager = Objects.requireNonNull(transactionManager, "transactionManager");
        this.auditLogger = Objects.requireNonNull(auditLogger, "auditLogger");
    }

    @Override
    public PaymentResult processCardPayment(PaymentRequest request, String cardToken) {
        Objects.requireNonNull(request, "request");
        CardTokens.requireToken(cardToken);      // never a card number: the processor only ever sees tokens
        requireNoActiveTransaction("processCardPayment");

        // Tx-A: record the attempt before contacting the processor.
        CardPayment pending = inTransaction(() -> {
            ensureNoOpenOrSuccessfulPayment(request.getPayableId(), request.getPayableType());
            CardPayment payment = new CardPayment(request.getPayableId(), request.getPayableType(), request.getAmount(),
                    request.getDescription());
            paymentRepository.save(payment);
            auditLogger.record(new AuditEntry(null, AuditAction.PAYMENT, TARGET, payment.getId(),
                    "Card payment started for " + request.getPayableType() + " " + request.getPayableId()));
            return payment;
        });

        // External call with no active transaction.
        ProcessorResponse response;
        try {
            response = paymentProcessor.authorize(toProcessorRequest(pending, cardToken));
        } catch (RuntimeException e) {
            LOGGER.warning("Card authorization outcome unknown; payment " + pending.getId() + " stays PENDING: " + e);
            return toResult(pending);
        }

        // Tx-B: record the outcome on the freshly loaded payment.
        try {
            return inTransaction(() -> {
                Payment payment = findPayment(pending.getId());
                if (!payment.isOpen()) {                 // resolved concurrently: never overwrite the stored outcome
                    return toResult(payment);
                }
                CardPayment card = (CardPayment) payment;
                card.applyProcessorResponse(response.isApproved(), response.getProcessorReference(), response.getMessage());
                if (card.wasSuccessful()) {
                    card.issueReceipt(generateReceiptNumber());
                }
                paymentRepository.save(card);
                auditLogger.record(new AuditEntry(null, AuditAction.PAYMENT, TARGET, card.getId(),
                        (card.wasSuccessful() ? "Card payment approved " : "Card payment declined ")
                                + card.getAmount() + (response.getMessage() == null ? "" : ": " + response.getMessage())));
                return toResult(card);
            });
        } catch (RuntimeException e) {
            LOGGER.severe("Processor outcome not recorded for payment " + pending.getId() + " (approved="
                    + response.isApproved() + ", reference=" + response.getProcessorReference()
                    + "); the payment stays PENDING until resolved: " + e);
            throw e;
        }
    }

    @Override
    public PaymentResult createCounterPayment(PaymentRequest request) {
        Objects.requireNonNull(request, "request");
        return inTransaction(() -> {
            ensureNoOpenOrSuccessfulPayment(request.getPayableId(), request.getPayableType());
            CounterPayment payment = new CounterPayment(request.getPayableId(), request.getPayableType(),
                    request.getAmount(), request.getDescription());
            paymentRepository.save(payment);
            auditLogger.record(new AuditEntry(null, AuditAction.PAYMENT, TARGET, payment.getId(),
                    "Counter payment requested for " + request.getPayableType() + " " + request.getPayableId()));
            return toResult(payment);
        });
    }

    /**
     * Confirms an open counter payment. A repeat for a payment that already succeeded returns the existing result
     * (never a new payment); a voided payment is rejected.
     */
    @Override
    public PaymentResult confirmCounterPayment(UUID paymentId, UUID payableId, PayableType payableType,
                                               UUID confirmedByAccountId) {
        Objects.requireNonNull(confirmedByAccountId, "confirmedByAccountId");
        return inTransaction(() -> {
            Payment payment = findPayment(paymentId);
            if (!payment.belongsTo(payableId, payableType)) {
                throw new ValidationException("Payment " + paymentId + " does not belong to " + payableType + " " + payableId);
            }
            if (!(payment instanceof CounterPayment)) {
                throw new ValidationException("Payment " + paymentId + " is not a counter payment");
            }
            if (payment.wasSuccessful()) {
                return toResult(payment);
            }
            CounterPayment counter = (CounterPayment) payment;
            counter.confirm(confirmedByAccountId);              // IllegalStateException if VOIDED
            counter.issueReceipt(generateReceiptNumber());
            paymentRepository.save(counter);                    // conditional PENDING → COMPLETED (PH-14)
            auditLogger.record(new AuditEntry(confirmedByAccountId, AuditAction.PAYMENT, TARGET, paymentId,
                    "Counter payment confirmed " + counter.getAmount()));
            return toResult(counter);
        });
    }

    @Override
    public Optional<PaymentResult> findOpenPayment(UUID payableId, PayableType payableType) {
        return paymentRepository.findOpenByPayable(payableId, payableType).map(this::toResult);
    }

    @Override
    public Optional<PaymentResult> findSuccessfulPayment(UUID payableId, PayableType payableType) {
        return paymentRepository.findSuccessfulByPayable(payableId, payableType).map(this::toResult);
    }

    @Override
    public List<PaymentResult> getPaymentHistory(UUID payableId, PayableType payableType) {
        return paymentRepository.findByPayable(payableId, payableType).stream()
                .sorted(Comparator.comparing(Payment::getCreatedAt))
                .map(this::toResult)
                .collect(Collectors.toList());
    }

    /** Voids an open COUNTER payment (repeat on VOIDED is a no-op). A PENDING CARD payment must be resolved instead. */
    @Override
    public void cancelPendingPayment(UUID paymentId, String reason, UUID cancelledByAccountId) {
        inTransaction(() -> {
            Payment payment = findPayment(paymentId);
            if (payment.requiresExternalAuthorization()) {
                throw new IllegalStateException("A pending card payment cannot be voided; resolve it with the processor outcome");
            }
            if (payment.getStatus() == PaymentStatus.VOIDED) {
                return null;
            }
            payment.cancelPending(reason);
            paymentRepository.save(payment);
            auditLogger.record(new AuditEntry(cancelledByAccountId, AuditAction.CANCEL, TARGET, paymentId,
                    "Counter payment voided: " + reason));
            return null;
        });
    }

    @Override
    public List<PaymentResult> findStalePendingCardPayments(LocalDateTime olderThan) {
        Objects.requireNonNull(olderThan, "olderThan");
        return paymentRepository.findOpenByMethodOlderThan(PaymentMethodType.CARD, olderThan).stream()
                .map(this::toResult).collect(Collectors.toList());
    }

    /**
     * Records the processor outcome of an unresolved card payment, as confirmed by a manager with the processor.
     * A repeat with the same outcome returns the current result; a conflicting outcome is rejected.
     */
    @Override
    public PaymentResult resolvePendingCardPayment(UUID paymentId, boolean approved, String processorReference,
                                                   UUID resolvedByAccountId) {
        Objects.requireNonNull(resolvedByAccountId, "resolvedByAccountId");
        return inTransaction(() -> {
            Payment payment = findPayment(paymentId);
            if (!(payment instanceof CardPayment)) {
                throw new ValidationException("Payment " + paymentId + " is not a card payment");
            }
            if (!payment.isOpen()) {
                boolean sameOutcome = approved ? payment.wasSuccessful() : payment.getStatus() == PaymentStatus.FAILED;
                if (sameOutcome) {
                    return toResult(payment);
                }
                throw new IllegalStateException("Payment " + paymentId + " is already resolved: " + payment.getStatus());
            }
            CardPayment card = (CardPayment) payment;
            card.applyProcessorResponse(approved, processorReference,
                    approved ? "Approved (resolved manually)" : "Declined (resolved manually)");
            if (card.wasSuccessful()) {
                card.issueReceipt(generateReceiptNumber());
            }
            paymentRepository.save(card);
            auditLogger.record(new AuditEntry(resolvedByAccountId, AuditAction.PAYMENT, TARGET, paymentId,
                    "Pending card payment resolved as " + (approved ? "approved" : "declined")
                            + (processorReference == null ? "" : " (" + processorReference + ")")));
            return toResult(card);
        });
    }

    @Override
    public UUID requestRefund(UUID paymentId, Money amount, String reason, UUID requestedByAccountId) {
        return inTransaction(() -> {
            Payment payment = findPayment(paymentId);
            Refund refund = payment.requestRefund(amount, reason, requestedByAccountId);
            paymentRepository.save(payment);
            auditLogger.record(new AuditEntry(requestedByAccountId, AuditAction.REFUND, TARGET, paymentId,
                    "Refund " + refund.getId() + " requested: " + amount + " (" + reason + ")"));
            return refund.getId();
        });
    }

    /**
     * Processes a REQUESTED refund. PROCESSED is returned again for a repeat; REJECTED is refused. For a card payment
     * the processor is called with no active transaction; if it does not approve, the refund stays REQUESTED (a manager
     * can then reject it) and REQUESTED is returned. A counter refund is recorded directly (cash returned at the counter).
     */
    @Override
    public RefundStatus processRefund(UUID paymentId, UUID refundId, UUID processedByAccountId) {
        Objects.requireNonNull(processedByAccountId, "processedByAccountId");
        Payment snapshot = findPayment(paymentId);
        Refund refund = snapshot.findRefund(refundId).orElseThrow(() -> new NotFoundException("Refund", refundId));
        if (refund.getStatus() == RefundStatus.PROCESSED) {
            return RefundStatus.PROCESSED;
        }
        if (refund.getStatus() == RefundStatus.REJECTED) {
            throw new IllegalStateException("Refund " + refundId + " was rejected");
        }
        String processorReference = null;
        if (snapshot.requiresExternalAuthorization()) {
            requireNoActiveTransaction("processRefund");
            ProcessorResponse response = paymentProcessor.refund(refundId,
                    ((CardPayment) snapshot).getProcessorReference(), refund.getAmount().getAmount());
            if (!response.isApproved()) {
                inTransaction(() -> {
                    auditLogger.record(new AuditEntry(processedByAccountId, AuditAction.REFUND, TARGET, paymentId,
                            "Processor did not approve refund " + refundId + ": " + response.getMessage()));
                    return null;
                });
                return RefundStatus.REQUESTED;
            }
            processorReference = response.getProcessorReference();
        }
        String reference = processorReference;
        return inTransaction(() -> {
            Payment payment = findPayment(paymentId);
            payment.recordRefundProcessed(refundId, processedByAccountId, reference);   // no-op if already PROCESSED
            paymentRepository.save(payment);
            auditLogger.record(new AuditEntry(processedByAccountId, AuditAction.REFUND, TARGET, paymentId,
                    "Refund " + refundId + " processed" + (reference == null ? " at the counter" : " (" + reference + ")")));
            return RefundStatus.PROCESSED;
        });
    }

    @Override
    public void rejectRefund(UUID paymentId, UUID refundId, UUID processedByAccountId, String reason) {
        inTransaction(() -> {
            Payment payment = findPayment(paymentId);
            payment.rejectRefund(refundId, processedByAccountId, reason);
            paymentRepository.save(payment);
            auditLogger.record(new AuditEntry(processedByAccountId, AuditAction.REFUND, TARGET, paymentId,
                    "Refund " + refundId + " rejected: " + reason));
            return null;
        });
    }

    @Override
    public PaymentResult getPaymentResult(UUID paymentId) {
        return toResult(findPayment(paymentId));
    }

    @Override
    public Receipt getReceipt(UUID paymentId) {
        return findPayment(paymentId).getReceipt().orElseThrow(() -> new NotFoundException("Receipt", paymentId));
    }

    /**
     * Revenue for [from 00:00, (to + 1) 00:00). {@code grossCollected[.<PayableType>]}: historically successful payments
     * by {@code completedAt} (refunded payments still count); {@code refundsProcessed[.<PayableType>]}: PROCESSED refunds
     * by {@code processedAt}; {@code netCollected} = gross − refunds; counts {@code paymentCount[.<method>]} and
     * {@code refundCount}. Failed, voided and pending attempts are never counted. Refunds use {@code findAll()} and are
     * filtered in memory (PH-15).
     */
    @Override
    public MetricSummary getRevenueSummary(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new ValidationException("Start date must not be after end date");
        }
        LocalDateTime start = from.atStartOfDay();
        LocalDateTime end = to.plusDays(1).atStartOfDay();
        Map<String, BigDecimal> metrics = new LinkedHashMap<>();
        metrics.put("grossCollected", BigDecimal.ZERO);
        metrics.put("refundsProcessed", BigDecimal.ZERO);
        metrics.put("netCollected", BigDecimal.ZERO);
        metrics.put("paymentCount", BigDecimal.ZERO);
        metrics.put("refundCount", BigDecimal.ZERO);
        for (PayableType type : PayableType.values()) {
            metrics.put("grossCollected." + type, BigDecimal.ZERO);
            metrics.put("refundsProcessed." + type, BigDecimal.ZERO);
        }
        for (PaymentMethodType method : PaymentMethodType.values()) {
            metrics.put("paymentCount." + method, BigDecimal.ZERO);
        }
        for (Payment p : paymentRepository.findCompletedBetween(start, end)) {
            if (!p.wasSuccessful() || p.getCompletedAt().isBefore(start) || !p.getCompletedAt().isBefore(end)) {
                continue;
            }
            BigDecimal amount = p.getAmount().getAmount();
            metrics.merge("grossCollected", amount, BigDecimal::add);
            metrics.merge("grossCollected." + p.getPayableType(), amount, BigDecimal::add);
            metrics.merge("paymentCount", BigDecimal.ONE, BigDecimal::add);
            metrics.merge("paymentCount." + p.getMethodType(), BigDecimal.ONE, BigDecimal::add);
        }
        for (Payment p : paymentRepository.findAll()) {
            for (Refund r : p.getRefunds()) {
                if (r.getStatus() != RefundStatus.PROCESSED || r.getProcessedAt().isBefore(start)
                        || !r.getProcessedAt().isBefore(end)) {
                    continue;
                }
                BigDecimal amount = r.getAmount().getAmount();
                metrics.merge("refundsProcessed", amount, BigDecimal::add);
                metrics.merge("refundsProcessed." + p.getPayableType(), amount, BigDecimal::add);
                metrics.merge("refundCount", BigDecimal.ONE, BigDecimal::add);
            }
        }
        metrics.put("netCollected", metrics.get("grossCollected").subtract(metrics.get("refundsProcessed")));
        return new MetricSummary("payment", from, to, metrics);
    }

    private void ensureNoOpenOrSuccessfulPayment(UUID payableId, PayableType payableType) {
        if (paymentRepository.findSuccessfulByPayable(payableId, payableType).isPresent()) {
            throw new IllegalStateException(payableType + " " + payableId + " has already been paid");
        }
        if (paymentRepository.findOpenByPayable(payableId, payableType).isPresent()) {
            throw new IllegalStateException(payableType + " " + payableId + " already has an open payment");
        }
    }

    private ProcessorRequest toProcessorRequest(CardPayment payment, String cardToken) {
        return new ProcessorRequest(payment.getId(), payment.getAmount().getAmount(), cardToken, payment.getDescription());
    }

    private Payment findPayment(UUID paymentId) {
        return paymentRepository.findById(paymentId).orElseThrow(() -> new NotFoundException(TARGET, paymentId));
    }

    private PaymentResult toResult(Payment payment) {
        return new PaymentResult(payment.getId(), payment.getPayableId(), payment.getPayableType(),
                payment.getMethodType(), payment.getStatus(), payment.getAmount(), payment.getRefundedTotal(),
                payment.getStatusReason(), payment.getCreatedAt(), payment.getCompletedAt());
    }

    /** Format {@code MC-yyyyMMdd-XXXXXXXX}; uniqueness is enforced by the database (unique receipt number, PH-14). */
    private String generateReceiptNumber() {
        return "MC-" + LocalDate.now().format(RECEIPT_DATE) + "-"
                + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase(Locale.ROOT);
    }

    private void requireNoActiveTransaction(String operation) {
        if (transactionManager.isTransactionActive()) {
            throw new IllegalStateException(operation + " calls the external payment processor and must not run inside a transaction");
        }
    }

    /**
     * Begin → work → commit; on failure, rollback and rethrow the original failure. A rollback failure is attached to
     * it as a suppressed exception rather than replacing it (R-J2-01).
     */
    private <T> T inTransaction(Supplier<T> work) {
        Transaction transaction = transactionManager.begin();
        try {
            T result = work.get();
            transactionManager.commit(transaction);
            return result;
        } catch (RuntimeException | Error e) {           // Errors too: never leave the transaction bound
            try {
                transactionManager.rollback(transaction);
            } catch (RuntimeException rollbackFailure) {
                e.addSuppressed(rollbackFailure);
            }
            throw e;
        }
    }
}

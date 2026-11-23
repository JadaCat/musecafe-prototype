package com.musecafe.payment.service;

import com.musecafe.common.MetricSummary;
import com.musecafe.common.Money;
import com.musecafe.common.PayableType;
import com.musecafe.payment.model.Receipt;
import com.musecafe.payment.model.RefundStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * FC-04 payment contract (UML D4).
 * <ul>
 *   <li>{@link #processCardPayment} and the card path of {@link #processRefund} must be called with <b>no active
 *       transaction</b>: they call the external processor between their own short transactions, and they reject the
 *       call (IllegalStateException) if a transaction is active.</li>
 *   <li>Other writes join the caller's transaction if one is active.</li>
 *   <li>At most one open and one historically successful payment per payable.</li>
 *   <li>Role checks for staff actions are made by the calling module or controller (payment has no account dependency).</li>
 * </ul>
 */
public interface PaymentService {

    PaymentResult processCardPayment(PaymentRequest request, String cardToken);

    PaymentResult createCounterPayment(PaymentRequest request);

    PaymentResult confirmCounterPayment(UUID paymentId, UUID payableId, PayableType payableType, UUID confirmedByAccountId);

    Optional<PaymentResult> findOpenPayment(UUID payableId, PayableType payableType);

    Optional<PaymentResult> findSuccessfulPayment(UUID payableId, PayableType payableType);

    List<PaymentResult> getPaymentHistory(UUID payableId, PayableType payableType);

    void cancelPendingPayment(UUID paymentId, String reason, UUID cancelledByAccountId);

    List<PaymentResult> findStalePendingCardPayments(LocalDateTime olderThan);

    PaymentResult resolvePendingCardPayment(UUID paymentId, boolean approved, String processorReference, UUID resolvedByAccountId);

    UUID requestRefund(UUID paymentId, Money amount, String reason, UUID requestedByAccountId);

    RefundStatus processRefund(UUID paymentId, UUID refundId, UUID processedByAccountId);

    void rejectRefund(UUID paymentId, UUID refundId, UUID processedByAccountId, String reason);

    PaymentResult getPaymentResult(UUID paymentId);

    Receipt getReceipt(UUID paymentId);

    MetricSummary getRevenueSummary(LocalDate from, LocalDate to);
}

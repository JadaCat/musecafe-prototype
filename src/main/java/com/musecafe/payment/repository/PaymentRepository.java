package com.musecafe.payment.repository;

import com.musecafe.common.PayableType;
import com.musecafe.middleware.data.Repository;
import com.musecafe.payment.model.Payment;
import com.musecafe.payment.model.PaymentMethodType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence contract for payments and their refunds and receipt (UML D4). Implementation: IC1.
 * <ul>
 *   <li>{@code findOpenByPayable}: the PENDING attempt, if any. {@code findSuccessfulByPayable}: the attempt with
 *       {@code completedAt} set, whatever its current status (refunded payments included).</li>
 *   <li>{@code findCompletedBetween(from, to)}: payments whose {@code completedAt} is in {@code [from, to)}, whatever
 *       their current status. {@code findOpenByMethodOlderThan}: PENDING payments of the method created before the
 *       given time.</li>
 *   <li>{@code findById} inside an active transaction locks the payment row ({@code FOR UPDATE}).</li>
 *   <li>{@code save}: status changes out of PENDING are conditional ({@code WHERE status = 'PENDING'}); if no row is
 *       updated the implementation must not overwrite the stored outcome and must signal the conflict so the service
 *       reloads. Refunds are inserted if absent; a refund moves to PROCESSED only from REQUESTED.</li>
 *   <li>Database: partial unique index on (payable_id, payable_type) WHERE status = 'PENDING' (at most one open
 *       attempt) and WHERE completed_at IS NOT NULL (at most one historically successful payment); unique receipt
 *       number.</li>
 * </ul>
 * <p><b>PLACEHOLDER (IC1, PH-08, PH-14):</b> interface only; no implementation is shipped in the structural phase.
 */
public interface PaymentRepository extends Repository<Payment, UUID> {

    List<Payment> findByPayable(UUID payableId, PayableType payableType);

    Optional<Payment> findOpenByPayable(UUID payableId, PayableType payableType);

    Optional<Payment> findSuccessfulByPayable(UUID payableId, PayableType payableType);

    List<Payment> findCompletedBetween(LocalDateTime from, LocalDateTime to);

    List<Payment> findOpenByMethodOlderThan(PaymentMethodType methodType, LocalDateTime olderThan);
}

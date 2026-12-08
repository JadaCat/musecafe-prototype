package com.musecafe.middleware.payment;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Simulated card processor (UML D1). No real gateway is contacted (approved scope).
 * <p>
 * Deduplicates by idempotency key ({@code requestId} for authorizations, {@code refundId} for refunds):
 * the same key with the same details returns the stored response; the same key with different details
 * returns a rejected "idempotency key conflict" response. State is in memory and lost on restart.
 * <p>
 * Deterministic simulation (Milestone 2 P4), see {@link CardTokens}:
 * <ul>
 *   <li>{@code tok_error}: throws {@link ProcessorUnavailableException} (no answer, outcome unknown); nothing is
 *       stored, so a retry with the same key fails the same way.</li>
 *   <li>{@code tok_decline}: declined.</li>
 *   <li>A value that looks like a card number: declined without being stored (the service rejects such values before
 *       calling the processor; this is a second line of defence).</li>
 *   <li>Any other non-blank token with a positive amount: approved. Otherwise declined.</li>
 * </ul>
 * A refund is approved when a processor reference and a positive amount are supplied.
 */
public class StubCardPaymentProcessor implements PaymentProcessor {

    private Map<UUID, ProcessorResponse> responsesByKey;
    private Map<UUID, String> fingerprintsByKey;

    public StubCardPaymentProcessor() {
        this.responsesByKey = new ConcurrentHashMap<>();
        this.fingerprintsByKey = new ConcurrentHashMap<>();
    }

    @Override
    public synchronized ProcessorResponse authorize(ProcessorRequest request) {
        Objects.requireNonNull(request, "request");
        if (CardTokens.looksLikeCardNumber(request.getCardToken())) {
            return new ProcessorResponse(false, null, "Declined (simulated): card numbers are not accepted");
        }
        if (CardTokens.ERROR.equals(request.getCardToken())) {
            throw new ProcessorUnavailableException("Simulated processor error: no answer, outcome unknown");
        }
        String fingerprint = "AUTH|" + normalise(request.getAmount()) + "|" + request.getCardToken()
                + "|" + request.getDescription();
        Optional<ProcessorResponse> replay = replayOrReject(request.getRequestId(), fingerprint);
        if (replay.isPresent()) {
            return replay.get();
        }
        boolean approved = request.getCardToken() != null && !request.getCardToken().isBlank()
                && !CardTokens.DECLINE.equals(request.getCardToken()) && request.getAmount().signum() > 0;
        ProcessorResponse response = approved
                ? new ProcessorResponse(true, "STUB-AUTH-" + UUID.randomUUID(), "Approved (simulated)")
                : new ProcessorResponse(false, null, "Declined (simulated)");
        responsesByKey.put(request.getRequestId(), response);
        fingerprintsByKey.put(request.getRequestId(), fingerprint);
        return response;
    }

    @Override
    public synchronized ProcessorResponse refund(UUID refundId, String processorReference, BigDecimal amount) {
        Objects.requireNonNull(refundId, "refundId");
        Objects.requireNonNull(amount, "amount");
        String fingerprint = "REFUND|" + processorReference + "|" + normalise(amount);
        Optional<ProcessorResponse> replay = replayOrReject(refundId, fingerprint);
        if (replay.isPresent()) {
            return replay.get();
        }
        boolean approved = processorReference != null && !processorReference.isBlank() && amount.signum() > 0;
        ProcessorResponse response = approved
                ? new ProcessorResponse(true, "STUB-REFUND-" + UUID.randomUUID(), "Refunded (simulated)")
                : new ProcessorResponse(false, null, "Refund rejected (simulated)");
        responsesByKey.put(refundId, response);
        fingerprintsByKey.put(refundId, fingerprint);
        return response;
    }

    /**
     * @return empty if the key is new; the stored response if the details match;
     *         a rejected response if the key was used with different details
     */
    private Optional<ProcessorResponse> replayOrReject(UUID key, String fingerprint) {
        String stored = fingerprintsByKey.get(key);
        if (stored == null) {
            return Optional.empty();
        }
        if (stored.equals(fingerprint)) {
            return Optional.of(responsesByKey.get(key));
        }
        return Optional.of(new ProcessorResponse(false, null, "idempotency key conflict"));
    }

    private static String normalise(BigDecimal amount) {
        return amount.stripTrailingZeros().toPlainString();
    }
}

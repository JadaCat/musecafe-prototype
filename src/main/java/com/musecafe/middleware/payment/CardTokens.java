package com.musecafe.middleware.payment;

import com.musecafe.common.ValidationException;
import java.util.regex.Pattern;

/**
 * Card tokens for the simulated processor (Milestone 2 P4). The system only ever handles tokens, never card numbers.
 * <ul>
 *   <li>A token is 1–100 characters of letters, digits, {@code _} or {@code -}, for example {@code tok_visa}.</li>
 *   <li>A value containing a run of 12 or more digits (spaces and dashes ignored) looks like a card number (PAN) and
 *       is rejected before any payment is recorded. Error messages never repeat the rejected value.</li>
 *   <li>Deterministic simulation: {@link #DECLINE} is declined, {@link #ERROR} makes the processor fail with an
 *       unknown outcome, every other valid token is approved.</li>
 * </ul>
 */
public final class CardTokens {

    /** Always declined by the simulated processor. */
    public static final String DECLINE = "tok_decline";

    /** The simulated processor fails without an answer (outcome unknown; the payment stays PENDING). */
    public static final String ERROR = "tok_error";

    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{1,100}");
    private static final Pattern CARD_NUMBER = Pattern.compile("\\d{12,}");

    private CardTokens() {
    }

    /** @return true if the value contains a run of 12+ digits once spaces and dashes are removed */
    public static boolean looksLikeCardNumber(String value) {
        return value != null && CARD_NUMBER.matcher(value.replaceAll("[\\s-]", "")).find();
    }

    /**
     * @throws ValidationException if the value is missing, is (or contains) a card number, or is not a valid token;
     *                             the message never includes the value
     */
    public static void requireToken(String value) {
        if (value == null || value.isBlank()) {
            throw new ValidationException("A card token is required");
        }
        if (looksLikeCardNumber(value)) {
            throw new ValidationException("Card numbers are not accepted; send a card token instead");
        }
        if (!TOKEN.matcher(value).matches()) {
            throw new ValidationException("Invalid card token format");
        }
    }
}

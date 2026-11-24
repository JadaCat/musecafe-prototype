package com.musecafe.middleware.payment;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.musecafe.common.ValidationException;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Deterministic simulation and card-number protection (Milestone 2 P4). */
class StubCardPaymentProcessorTest {

    private final StubCardPaymentProcessor processor = new StubCardPaymentProcessor();

    private static ProcessorRequest request(UUID key, String token) {
        return new ProcessorRequest(key, new BigDecimal("12.50"), token, "Order 1");
    }

    @Test
    void validTokensAreApprovedDeclineIsDeclinedAndErrorHasNoAnswer() {
        ProcessorResponse approved = processor.authorize(request(UUID.randomUUID(), "tok_visa"));
        assertTrue(approved.isApproved());
        assertTrue(approved.getProcessorReference().startsWith("STUB-AUTH-"));

        ProcessorResponse declined = processor.authorize(request(UUID.randomUUID(), CardTokens.DECLINE));
        assertFalse(declined.isApproved());
        assertEquals(null, declined.getProcessorReference());

        UUID key = UUID.randomUUID();
        assertThrows(ProcessorUnavailableException.class, () -> processor.authorize(request(key, CardTokens.ERROR)));
        assertThrows(ProcessorUnavailableException.class, () -> processor.authorize(request(key, CardTokens.ERROR)),
                "nothing is stored for an unknown outcome, so a retry fails the same way");
    }

    @Test
    void theSameKeyReplaysTheSameAnswer() {
        UUID key = UUID.randomUUID();
        ProcessorResponse first = processor.authorize(request(key, "tok_visa"));
        ProcessorResponse replay = processor.authorize(request(key, "tok_visa"));
        assertEquals(first.getProcessorReference(), replay.getProcessorReference());
        assertFalse(processor.authorize(request(key, "tok_other")).isApproved(), "same key, different details");
    }

    @Test
    void cardNumbersAreDeclinedWithoutBeingStoredOrEchoed() {
        UUID key = UUID.randomUUID();
        ProcessorResponse response = processor.authorize(request(key, "4111 1111 1111 1111"));
        assertFalse(response.isApproved());
        assertFalse(response.getMessage().contains("4111"), "the number is never echoed");
        assertTrue(processor.authorize(request(key, "tok_visa")).isApproved(),
                "nothing was stored under the key, so a later token request is processed normally");
    }

    @Test
    void cardTokenRules() {
        assertTrue(CardTokens.looksLikeCardNumber("4111111111111111"));
        assertTrue(CardTokens.looksLikeCardNumber("4111-1111-1111-1111"));
        assertTrue(CardTokens.looksLikeCardNumber("tok_4111111111111111"), "a number hidden inside a token");
        assertFalse(CardTokens.looksLikeCardNumber("tok_visa"));
        assertFalse(CardTokens.looksLikeCardNumber("tok_12345678901"), "11 digits is not a card number");

        assertDoesNotThrow(() -> CardTokens.requireToken("tok_visa"));
        assertDoesNotThrow(() -> CardTokens.requireToken(CardTokens.DECLINE));
        ValidationException pan = assertThrows(ValidationException.class,
                () -> CardTokens.requireToken("5500 0000 0000 0004"));
        assertFalse(pan.getMessage().contains("5500"));
        assertThrows(ValidationException.class, () -> CardTokens.requireToken(" "));
        assertThrows(ValidationException.class, () -> CardTokens.requireToken(null));
        assertThrows(ValidationException.class, () -> CardTokens.requireToken("tok visa!"));
        assertThrows(ValidationException.class, () -> CardTokens.requireToken("t".repeat(101)));
    }
}

/**
 * Muse Café checkout and payment flows (Milestone 3, F5). No DOM; the API and attempt store are injected so the
 * flows are unit-tested in Node. pages/checkout.js and pages/order.js wire them to the screens.
 *
 *   POST /api/checkout  header Idempotency-Key, body {cardToken}  → the order, always 200 once it exists,
 *        whatever the payment outcome; 400 bad key/token; 409 empty cart, unavailable items, or a payment for this
 *        order already in progress / finished without success
 *   POST /api/orders/{orderId}/payment  body {cardToken}  → the order; 409 already paid or payment pending; 404
 *   GET  /api/orders/{orderId}  → the order, reconciled with its payments; 404 also for another customer's order
 *
 * Order: {orderId, orderNumber, status: AWAITING_PAYMENT|PAYMENT_PENDING|PAID, items, subtotal, total, placedAt,
 *         paidAt, payment: {status, statusReason, receiptNumber, …}|null, canRetryPayment}
 */

/** The simulated processor's demonstration tokens (docs/API-REFERENCE.md, "Payment simulation"). */
export const PAYMENT_OPTIONS = Object.freeze([
    Object.freeze({ token: "tok_visa", label: "Approved payment", description: "The simulated payment succeeds." }),
    Object.freeze({ token: "tok_decline", label: "Declined payment", description: "The simulated card is declined; you can retry." }),
    Object.freeze({ token: "tok_error", label: "Unknown payment outcome", description: "The simulated processor never answers; the payment stays pending." }),
]);
export const DEFAULT_TOKEN = "tok_visa";

/** Only the three demonstration tokens are ever sent. Anything else (and never a card number) is refused. */
export function isDemoToken(token) {
    return PAYMENT_OPTIONS.some((option) => option.token === token);
}

export function paymentOption(token) {
    return PAYMENT_OPTIONS.find((option) => option.token === token) ?? null;
}

/**
 * What an order means for the customer, from the server's statuses only:
 *   "paid"      PAID
 *   "pending"   PAYMENT_PENDING (outcome unknown; never retried automatically)
 *   "declined"  AWAITING_PAYMENT, last payment FAILED, retry allowed
 *   "unpaid"    AWAITING_PAYMENT, no payment attempt yet, retry allowed
 *   "waiting"   AWAITING_PAYMENT but no retry allowed (a payment is being decided)
 *   "unknown"   anything else
 */
export function classifyOrder(order) {
    const status = order?.status;
    if (status === "PAID") return "paid";
    if (status === "PAYMENT_PENDING") return "pending";
    if (status === "AWAITING_PAYMENT") {
        if (!order.canRetryPayment) return "waiting";
        return order.payment ? "declined" : "unpaid";
    }
    return "unknown";
}

const CART_PROBLEM = /cart is empty|no longer available/i;

/**
 * Checkout with idempotency. submit(cardToken) resolves (never throws) with:
 *   {status: "placed", order, outcome}        an order came back (paid, declined or pending): attempt cleared
 *   {status: "unconfirmed", message}          outcome unknown (network, 5xx, "in progress"): attempt kept
 *   {status: "rejected", message}             refused before an order existed (empty cart, unavailable): cleared
 *   {status: "error", message}                other refusal (400/403): cleared
 *   {status: "unauthorized"}                  401: attempt kept for after signing in
 *   {status: "busy"}                          a checkout request is already running
 */
export function createCheckout({ api, attempts, accountId }) {
    let inFlight = false;

    async function submit(chosenToken) {
        if (inFlight) return { status: "busy" };
        const existing = attempts.get(accountId);
        // Recovery resends the same request: same key, same token. A new attempt gets a new key.
        if (!existing && !isDemoToken(chosenToken)) {
            return { status: "error", message: "Choose one of the demonstration payment options." };
        }
        const attempt = existing ?? attempts.start(accountId, chosenToken);
        inFlight = true;
        try {
            const order = await api.checkout(attempt.cardToken, attempt.key);
            if (!order || !order.orderId) {
                return { status: "unconfirmed", message: "We couldn't read the answer to your checkout. Check again to see your order." };
            }
            attempts.clear();
            return { status: "placed", order, outcome: classifyOrder(order) };
        } catch (error) {
            return describeCheckoutFailure(error, attempts);
        } finally {
            inFlight = false;
        }
    }

    return {
        submit,
        isBusy: () => inFlight,
        /** The unfinished attempt (to offer recovery), or null. */
        pending: () => attempts.get(accountId),
    };
}

function describeCheckoutFailure(error, attempts) {
    const status = typeof error?.status === "number" ? error.status : 0;
    if (status === 401) return { status: "unauthorized" };
    if (status === 0 || status >= 500) {
        return {
            status: "unconfirmed",
            message: "The connection dropped before Muse Café answered, so your order may or may not have been placed. Check again below: you won't be charged twice.",
        };
    }
    if (status === 409 && CART_PROBLEM.test(error.message ?? "")) {
        attempts.clear();
        return { status: "rejected", message: error.message };
    }
    if (status === 409) {
        // The order exists and its payment is in progress or has just finished: the same key will return it.
        return { status: "unconfirmed", message: "Your order is still being processed. Check again in a moment: you won't be charged twice." };
    }
    attempts.clear();
    if (status === 403) return { status: "error", message: "Only customer accounts can check out." };
    return { status: "error", message: error.message || "Checkout was refused. Please review your cart and try again." };
}

/**
 * Explicit payment retry for an existing order (never a new order). retry(orderId, token) resolves with:
 *   {status: "done", order, outcome}   the server's order after the attempt
 *   {status: "reload", message}        409: already paid, or a payment is pending: show the order as it is now
 *   {status: "unconfirmed", message}   network/5xx: don't assume; reload the order to see what happened
 *   {status: "error", message}         400/403/404
 *   {status: "unauthorized"} | {status: "busy"}
 */
export function createPaymentRetry({ api }) {
    let inFlight = false;

    async function retry(orderId, token) {
        if (inFlight) return { status: "busy" };
        if (!isDemoToken(token)) return { status: "error", message: "Choose one of the demonstration payment options." };
        inFlight = true;
        try {
            const order = await api.pay(orderId, token);
            return { status: "done", order, outcome: classifyOrder(order) };
        } catch (error) {
            const status = typeof error?.status === "number" ? error.status : 0;
            if (status === 401) return { status: "unauthorized" };
            if (status === 409) return { status: "reload", message: error.message || "This order's payment has changed." };
            if (status === 0 || status >= 500) {
                return { status: "unconfirmed", message: "We couldn't confirm the payment. Here is the order as Muse Café has it now." };
            }
            if (status === 404) return { status: "error", message: "We couldn't find that order." };
            if (status === 403) return { status: "error", message: "Only customer accounts can pay for orders." };
            return { status: "error", message: error.message || "The payment couldn't be started." };
        } finally {
            inFlight = false;
        }
    }

    return { retry, isBusy: () => inFlight };
}

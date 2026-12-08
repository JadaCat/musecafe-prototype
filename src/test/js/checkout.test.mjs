// Checkout, payment outcomes, retry and recovery (Milestone 3, F5). Run: node --test src/test/js/*.test.mjs
import { test } from "node:test";
import assert from "node:assert/strict";
import { DEFAULT_TOKEN, PAYMENT_OPTIONS, classifyOrder, createCheckout, createPaymentRetry, isDemoToken, paymentOption } from "../../main/resources/static/js/checkout.js";
import { createAttemptStore } from "../../main/resources/static/js/checkout-attempt.js";
import { cartModel } from "../../main/resources/static/js/cart-model.js";
import { createApiClient, createEndpoints } from "../../main/resources/static/js/api.js";
import { createSessionStore } from "../../main/resources/static/js/session.js";

// Orders shaped as in docs/API-REFERENCE.md.
const ITEMS = [{ lineNumber: 1, menuItemId: "m1", name: "Cappuccino", unitPrice: "4.50", quantity: 2, lineTotal: "9.00" }];
const order = (overrides = {}) => ({ orderId: "o-1", orderNumber: "MC-ORD-1", status: "PAID", items: ITEMS, subtotal: "9.00", total: "9.00", placedAt: "2026-11-24T10:00:00", paidAt: "2026-11-24T10:00:01",
    payment: { paymentId: "p1", status: "COMPLETED", statusReason: null, receiptNumber: "MC-R-1" }, canRetryPayment: false, ...overrides });
const PAID = order();
const DECLINED = order({ status: "AWAITING_PAYMENT", paidAt: null, payment: { paymentId: "p1", status: "FAILED", statusReason: "Declined (simulated)", receiptNumber: null }, canRetryPayment: true });
const PENDING = order({ status: "PAYMENT_PENDING", paidAt: null, payment: { paymentId: "p1", status: "PENDING", statusReason: null, receiptNumber: null }, canRetryPayment: false });
const err = (status, message) => ({ status, body: { error: { status, message } } });

function memoryStorage() {
    const map = new Map();
    return { getItem: (k) => (map.has(k) ? map.get(k) : null), setItem: (k, v) => map.set(k, String(v)), removeItem: (k) => map.delete(k), map };
}

/** Real API client over a scripted fetch; real attempt store over a shared "sessionStorage". */
function setUp(respond, { storage = memoryStorage(), accountId = "acct-1" } = {}) {
    const calls = [];
    const session = createSessionStore(null);
    session.save({ token: "tok-session", accountId });
    const fetch = async (url, init) => {
        calls.push({ key: `${init.method} ${url}`, headers: init.headers, body: init.body ? JSON.parse(init.body) : undefined });
        const result = await respond(calls.at(-1), calls.length);
        if (result === "network") throw new TypeError("Failed to fetch");
        return new Response(JSON.stringify(result.body), { status: result.status ?? 200 });
    };
    const api = createEndpoints(createApiClient({ fetch, tokenStore: session }));
    let n = 0;
    const attempts = createAttemptStore(storage, { newKey: () => `checkout-key-${++n}` });
    return { api, attempts, calls, storage, checkout: createCheckout({ api, attempts, accountId }), retry: createPaymentRetry({ api }) };
}

/* ---------- Eligibility and tokens ---------- */

test("checkout eligibility comes from the cart (empty and unavailable carts are refused)", () => {
    const line = { menuItemId: "m1", name: "Latte", categoryName: "Coffee", unitPrice: "4.25", quantity: 1, lineTotal: "4.25", orderable: true };
    assert.equal(cartModel({ items: [line], itemCount: 1, subtotal: "4.25", allItemsOrderable: true }).checkout.allowed, true);
    assert.equal(cartModel({ cartId: null, items: [], itemCount: 0, subtotal: "0.00", allItemsOrderable: true }).checkout.allowed, false);
    const blocked = cartModel({ items: [{ ...line, orderable: false }], itemCount: 1, subtotal: "0.00", allItemsOrderable: false }).checkout;
    assert.equal(blocked.allowed, false);
    assert.match(blocked.reason, /Latte/);
});

test("payment options are exactly the three documented demonstration tokens", () => {
    assert.deepEqual(PAYMENT_OPTIONS.map((o) => [o.token, o.label]), [
        ["tok_visa", "Approved payment"], ["tok_decline", "Declined payment"], ["tok_error", "Unknown payment outcome"],
    ]);
    assert.equal(DEFAULT_TOKEN, "tok_visa");
    assert.equal(paymentOption("tok_error").label, "Unknown payment outcome");
    for (const bad of ["4242424242424242", "tok_other", "", null, undefined]) assert.equal(isDemoToken(bad), false, String(bad));
    assert.throws(() => { PAYMENT_OPTIONS.push({}); }, TypeError, "frozen");
});

test("a non-demo token is refused without any request", async () => {
    const { checkout, calls } = setUp(() => ({ body: { data: PAID } }));
    assert.equal((await checkout.submit("4242 4242 4242 4242")).status, "error");
    assert.equal(calls.length, 0);
});

/* ---------- Successful checkout ---------- */

test("successful checkout: exact request, outcome from the body, attempt cleared", async () => {
    const { checkout, calls, attempts } = setUp(() => ({ body: { data: PAID } }));
    const result = await checkout.submit("tok_visa");
    assert.equal(result.status, "placed");
    assert.equal(result.outcome, "paid");
    assert.equal(result.order.orderNumber, "MC-ORD-1");
    assert.equal(calls[0].key, "POST /api/checkout");
    assert.deepEqual(calls[0].body, { cardToken: "tok_visa" });
    assert.equal(calls[0].headers["Idempotency-Key"], "checkout-key-1");
    assert.equal(calls[0].headers.Authorization, "Bearer tok-session");
    assert.equal(attempts.get("acct-1"), null);
});

test("each new checkout gets a new key once the previous one is settled", async () => {
    const { checkout, calls } = setUp(() => ({ body: { data: PAID } }));
    await checkout.submit("tok_visa");
    await checkout.submit("tok_visa");
    assert.deepEqual(calls.map((c) => c.headers["Idempotency-Key"]), ["checkout-key-1", "checkout-key-2"]);
});

/* ---------- Declined (HTTP 200) and unknown outcome ---------- */

test("declined payment is HTTP 200: the outcome is read from the body", async () => {
    const { checkout } = setUp(() => ({ status: 200, body: { data: DECLINED } }));
    const result = await checkout.submit("tok_decline");
    assert.equal(result.status, "placed");
    assert.equal(result.outcome, "declined");
});

test("unknown payment outcome: placed with a pending outcome, no retry offered", async () => {
    const { checkout, calls } = setUp(() => ({ body: { data: PENDING } }));
    const result = await checkout.submit("tok_error");
    assert.equal(result.outcome, "pending");
    assert.equal(calls.length, 1, "nothing is retried automatically");
});

test("classifyOrder covers every status combination", () => {
    assert.equal(classifyOrder(PAID), "paid");
    assert.equal(classifyOrder(DECLINED), "declined");
    assert.equal(classifyOrder(PENDING), "pending");
    assert.equal(classifyOrder(order({ status: "AWAITING_PAYMENT", payment: null, canRetryPayment: true })), "unpaid");
    assert.equal(classifyOrder(order({ status: "AWAITING_PAYMENT", canRetryPayment: false })), "waiting");
    assert.equal(classifyOrder(order({ status: "SOMETHING_NEW" })), "unknown");
    assert.equal(classifyOrder(null), "unknown");
});

/* ---------- Network interruption and recovery ---------- */

test("network failure: outcome unknown, the key is kept and reused on resubmission", async () => {
    const { checkout, calls, attempts } = setUp((c, n) => (n === 1 ? "network" : { body: { data: PAID } }));
    const lost = await checkout.submit("tok_visa");
    assert.equal(lost.status, "unconfirmed");
    assert.match(lost.message, /won't be charged twice/);
    assert.equal(attempts.get("acct-1").key, "checkout-key-1", "kept");
    const recovered = await checkout.submit("tok_decline");
    assert.equal(recovered.status, "placed");
    assert.equal(calls[1].headers["Idempotency-Key"], "checkout-key-1", "same key, never a fresh one after a timeout");
    assert.deepEqual(calls[1].body, { cardToken: "tok_visa" }, "the same request is resent (original token)");
    assert.equal(attempts.get("acct-1"), null);
});

test("a refresh mid-checkout: a new page (new store, same storage) resends the same key", async () => {
    const storage = memoryStorage();
    const before = setUp(() => "network", { storage });
    await before.checkout.submit("tok_visa");
    const after = setUp(() => ({ body: { data: PAID } }), { storage });
    assert.equal(after.checkout.pending().key, "checkout-key-1");
    await after.checkout.submit("tok_visa");
    assert.equal(after.calls[0].headers["Idempotency-Key"], "checkout-key-1");
});

test("5xx and 'already in progress' 409 keep the key (the order may exist)", async () => {
    const server = setUp(() => err(500, "Internal server error"));
    assert.equal((await server.checkout.submit("tok_visa")).status, "unconfirmed");
    assert.ok(server.attempts.get("acct-1"));
    const inProgress = setUp(() => err(409, "A payment for order MC-ORD-1 is already in progress"));
    const result = await inProgress.checkout.submit("tok_visa");
    assert.equal(result.status, "unconfirmed");
    assert.match(result.message, /still being processed/);
    assert.ok(inProgress.attempts.get("acct-1"));
});

test("cart refusals (409) clear the key: nothing was recorded", async () => {
    for (const message of ["The cart is empty", "These items are no longer available; remove them from the cart: Latte"]) {
        const { checkout, attempts } = setUp(() => err(409, message));
        const result = await checkout.submit("tok_visa");
        assert.equal(result.status, "rejected");
        assert.equal(result.message, message);
        assert.equal(attempts.get("acct-1"), null);
    }
});

test("401 keeps the attempt for after signing in; 400 and 403 clear it", async () => {
    const expired = setUp(() => err(401, "Authentication required"));
    assert.equal((await expired.checkout.submit("tok_visa")).status, "unauthorized");
    assert.ok(expired.attempts.get("acct-1"));
    const bad = setUp(() => err(400, "Card numbers are not accepted; send a card token instead"));
    assert.equal((await bad.checkout.submit("tok_visa")).status, "error");
    assert.equal(bad.attempts.get("acct-1"), null);
    const staff = setUp(() => err(403, "Requires one of the roles [CUSTOMER]"));
    assert.match((await staff.checkout.submit("tok_visa")).message, /Only customer accounts/);
});

/* ---------- Duplicate submits ---------- */

test("duplicate submits while a checkout runs send one request", async () => {
    let release;
    const gate = new Promise((resolve) => { release = resolve; });
    const { checkout, calls } = setUp(async () => { await gate; return { body: { data: PAID } }; });
    const first = checkout.submit("tok_visa");
    assert.equal(checkout.isBusy(), true);
    assert.equal((await checkout.submit("tok_visa")).status, "busy");
    assert.equal((await checkout.submit("tok_decline")).status, "busy");
    release();
    assert.equal((await first).status, "placed");
    assert.equal(calls.length, 1);
    assert.equal(checkout.isBusy(), false);
});

/* ---------- Explicit payment retry ---------- */

test("retry uses POST /api/orders/{id}/payment on the existing order, never checkout", async () => {
    const { retry, calls } = setUp(() => ({ body: { data: PAID } }));
    const result = await retry.retry("o-1", "tok_visa");
    assert.equal(result.status, "done");
    assert.equal(result.outcome, "paid");
    assert.deepEqual(calls.map((c) => c.key), ["POST /api/orders/o-1/payment"]);
    assert.deepEqual(calls[0].body, { cardToken: "tok_visa" });
    assert.equal(calls[0].headers["Idempotency-Key"], undefined);
});

test("retry declined again stays declined; non-demo tokens are refused locally", async () => {
    const { retry, calls } = setUp(() => ({ body: { data: DECLINED } }));
    assert.equal((await retry.retry("o-1", "tok_decline")).outcome, "declined");
    assert.equal((await retry.retry("o-1", "4242424242424242")).status, "error");
    assert.equal(calls.length, 1);
});

test("retry errors: 409 reloads, network does not assume, 404 explains", async () => {
    const paid = await setUp(() => err(409, "Order MC-ORD-1 has already been paid")).retry.retry("o-1", "tok_visa");
    assert.deepEqual(paid, { status: "reload", message: "Order MC-ORD-1 has already been paid" });
    const pending = await setUp(() => err(409, "The payment for order MC-ORD-1 has an unknown outcome and is being resolved; it cannot be retried yet")).retry.retry("o-1", "tok_visa");
    assert.equal(pending.status, "reload");
    const lost = await setUp(() => "network").retry.retry("o-1", "tok_visa");
    assert.equal(lost.status, "unconfirmed");
    const missing = await setUp(() => err(404, "Order not found: o-1")).retry.retry("o-1", "tok_visa");
    assert.equal(missing.status, "error");
});

test("duplicate retries while one runs send one request", async () => {
    let release;
    const gate = new Promise((resolve) => { release = resolve; });
    const { retry, calls } = setUp(async () => { await gate; return { body: { data: PAID } }; });
    const first = retry.retry("o-1", "tok_visa");
    assert.equal((await retry.retry("o-1", "tok_visa")).status, "busy");
    release();
    await first;
    assert.equal(calls.length, 1);
});

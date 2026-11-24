// Order history model (Milestone 3, F6). Run: node --test src/test/js/*.test.mjs
import { test } from "node:test";
import assert from "node:assert/strict";
import { orderSummary, ordersModel } from "../../main/resources/static/js/orders-model.js";

// Orders shaped exactly like GET /api/orders elements (OrderView).
const items = (q = 2) => [{ lineNumber: 1, menuItemId: "m1", name: "Cappuccino", unitPrice: "4.50", quantity: q, lineTotal: (4.5 * q).toFixed(2) }];
const PAID = { orderId: "o-paid", orderNumber: "MC-ORD-20261124-AAAA0003", status: "PAID", items: items(2), subtotal: "9.00", total: "9.00",
    placedAt: "2026-11-24T15:05:00.123456789", paidAt: "2026-11-24T15:05:01", canRetryPayment: false,
    payment: { paymentId: "p1", status: "COMPLETED", statusReason: null, receiptNumber: "MC-20261124-R3", attemptedAt: "x", completedAt: "y" } };
const DECLINED = { ...PAID, orderId: "o-declined", orderNumber: "MC-ORD-20261124-AAAA0002", status: "AWAITING_PAYMENT", paidAt: null, canRetryPayment: true,
    placedAt: "2026-11-24T12:00:00", payment: { paymentId: "p2", status: "FAILED", statusReason: "Declined (simulated)", receiptNumber: null } };
const PENDING = { ...PAID, orderId: "o-pending", orderNumber: "MC-ORD-20261123-AAAA0001", status: "PAYMENT_PENDING", paidAt: null, canRetryPayment: false,
    placedAt: "2026-11-23T09:30:00", payment: { paymentId: "p3", status: "PENDING", statusReason: null, receiptNumber: null } };
const UNPAID = { ...PAID, orderId: "o-unpaid", orderNumber: "MC-ORD-20261122-AAAA0000", status: "AWAITING_PAYMENT", paidAt: null, canRetryPayment: true,
    placedAt: "2026-11-22T08:00:00", payment: null };

test("no orders: empty history", () => {
    for (const value of [[], null, undefined, "nope", {}]) {
        const model = ordersModel(value);
        assert.equal(model.isEmpty, true);
        assert.equal(model.count, 0);
        assert.equal(model.countLabel, "0 orders");
    }
});

test("one paid order: every field from the server", () => {
    const model = ordersModel([PAID]);
    assert.equal(model.countLabel, "1 order");
    assert.deepEqual(model.orders[0], {
        id: "o-paid",
        number: "MC-ORD-20261124-AAAA0003",
        href: "/order.html?id=o-paid",
        placedAt: "24 Nov 2026, 3:05 pm",
        placedAtIso: "2026-11-24T15:05:00",
        total: "$9.00",
        status: "PAID",
        statusLabel: "Paid",
        statusTone: "success",
        paymentStatusCode: "COMPLETED",
        paymentLabel: "Completed",
        receiptNumber: "MC-20261124-R3",
        itemLabel: "2 items",
        outcome: "paid",
        nextStep: null,
    });
});

test("multiple orders keep the server's newest-first order (never re-sorted)", () => {
    const model = ordersModel([PAID, DECLINED, PENDING, UNPAID]);
    assert.deepEqual(model.orders.map((o) => o.number), [PAID, DECLINED, PENDING, UNPAID].map((o) => o.orderNumber));
    // Even if the server's order looked "wrong" by date, the page shows it as sent: the server is the source of truth.
    const reversed = ordersModel([UNPAID, PAID]);
    assert.deepEqual(reversed.orders.map((o) => o.id), ["o-unpaid", "o-paid"]);
});

test("paid, declined, awaiting-payment and pending orders are distinguished", () => {
    const [paid, declined, pending, unpaid] = ordersModel([PAID, DECLINED, PENDING, UNPAID]).orders;
    assert.equal(paid.outcome, "paid");
    assert.equal(declined.outcome, "declined");
    assert.equal(declined.statusLabel, "Awaiting payment");
    assert.equal(declined.paymentLabel, "Declined");
    assert.match(declined.nextStep.text, /declined.*try the payment again/i);
    assert.equal(unpaid.outcome, "unpaid");
    assert.equal(unpaid.paymentLabel, "No payment yet");
    assert.equal(unpaid.paymentStatusCode, null);
    assert.match(unpaid.nextStep.text, /hasn't been paid/);
    assert.equal(pending.outcome, "pending");
    assert.equal(pending.statusLabel, "Payment pending");
    assert.equal(pending.paymentLabel, "Pending");
});

test("a pending payment is never described as failed or safe to retry", () => {
    const pending = orderSummary(PENDING);
    assert.match(pending.nextStep.text, /don't pay again/);
    assert.doesNotMatch(pending.nextStep.text, /fail|declin|try (the payment )?again|retry/i);
    assert.equal(pending.nextStep.tone, "info");
});

test("receipt number only when the server provides one", () => {
    const model = ordersModel([PAID, DECLINED, PENDING, UNPAID]);
    assert.deepEqual(model.orders.map((o) => o.receiptNumber), ["MC-20261124-R3", null, null, null]);
});

test("totals are the server's strings, formatted only", () => {
    assert.equal(orderSummary({ ...PAID, total: "1234.50" }).total, "$1,234.50");
    assert.equal(orderSummary({ ...PAID, total: "0.10" }).total, "$0.10");
    assert.equal(orderSummary({ ...PAID, subtotal: "1.00", total: "9.00" }).total, "$9.00", "total, not subtotal");
});

test("links go to the existing order page with an encoded id", () => {
    assert.equal(orderSummary({ ...PAID, orderId: "a/b?c" }).href, "/order.html?id=a%2Fb%3Fc");
});

test("orders needing the customer's action are counted (declined and unpaid, not pending)", () => {
    assert.equal(ordersModel([PAID, DECLINED, PENDING, UNPAID]).needsAttention, 2);
});

test("malformed entries are dropped or degrade safely", () => {
    const model = ordersModel([null, { orderNumber: "no id" }, { orderId: "x", status: "SOMETHING_NEW", total: null }]);
    assert.equal(model.count, 1);
    assert.equal(model.orders[0].outcome, "unknown");
    assert.equal(model.orders[0].total, "—");
    assert.equal(model.orders[0].placedAt, "—");
});

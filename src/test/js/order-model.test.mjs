// Order confirmation rendering model (Milestone 3, F5). Run: node --test src/test/js/*.test.mjs
import { test } from "node:test";
import assert from "node:assert/strict";
import { orderModel } from "../../main/resources/static/js/order-model.js";

const BASE = {
    orderId: "8ae49504", orderNumber: "MC-ORD-20261124-7EBD1999", status: "PAID",
    items: [
        { lineNumber: 1, menuItemId: "m1", name: "Cappuccino", unitPrice: "4.50", quantity: 2, lineTotal: "9.00" },
        { lineNumber: 2, menuItemId: "m2", name: "Butter Croissant", unitPrice: "3.50", quantity: 2, lineTotal: "7.00" },
    ],
    subtotal: "16.00", total: "16.00", placedAt: "2026-11-24T03:44:20.856745906", paidAt: "2026-11-24T03:44:20.870586893",
    payment: { paymentId: "p1", status: "COMPLETED", statusReason: null, receiptNumber: "MC-20261124-5443A159" },
    canRetryPayment: false,
};

test("paid order: number, status, historical prices, totals, receipt", () => {
    const m = orderModel(BASE);
    assert.equal(m.outcome, "paid");
    assert.equal(m.number, "MC-ORD-20261124-7EBD1999");
    assert.equal(m.statusLabel, "Paid");
    assert.deepEqual(m.items[0], { line: 1, name: "Cappuccino", unitPrice: "$4.50", quantity: 2, lineTotal: "$9.00" });
    assert.equal(m.itemCount, 4);
    assert.equal(m.total, "$16.00");
    assert.equal(m.receiptNumber, "MC-20261124-5443A159");
    assert.equal(m.placedAt, "24 Nov 2026, 3:44 am");
    assert.equal(m.paidAt, "24 Nov 2026, 3:44 am");
    assert.equal(m.canRetry, false);
    assert.equal(m.title, "Order confirmed");
    assert.equal(m.tone, "success");
});

test("the total is the server's, never re-added", () => {
    assert.equal(orderModel({ ...BASE, total: "15.00" }).total, "$15.00");
});

test("declined order: retry offered, no receipt, the decline reason shown", () => {
    const m = orderModel({ ...BASE, status: "AWAITING_PAYMENT", paidAt: null, canRetryPayment: true,
        payment: { paymentId: "p1", status: "FAILED", statusReason: "Declined (simulated)", receiptNumber: null } });
    assert.equal(m.outcome, "declined");
    assert.equal(m.canRetry, true);
    assert.equal(m.receiptNumber, null);
    assert.equal(m.paidAt, null);
    assert.equal(m.paymentReason, "Declined (simulated)");
    assert.equal(m.paymentStatusCode, "FAILED");
    assert.match(m.message, /don't need to place a new order/);
});

test("pending order: no retry, explains that staff resolution isn't available", () => {
    const m = orderModel({ ...BASE, status: "PAYMENT_PENDING", paidAt: null, canRetryPayment: false,
        payment: { paymentId: "p1", status: "PENDING", statusReason: null, receiptNumber: null } });
    assert.equal(m.outcome, "pending");
    assert.equal(m.canRetry, false);
    assert.match(m.message, /won't try again automatically/);
    assert.match(m.message, /staff/);
    assert.equal(m.statusLabel, "Payment pending");
});

test("unpaid order (payment never attempted) offers payment", () => {
    const m = orderModel({ ...BASE, status: "AWAITING_PAYMENT", paidAt: null, payment: null, canRetryPayment: true });
    assert.equal(m.outcome, "unpaid");
    assert.equal(m.canRetry, true);
    assert.equal(m.paymentStatusCode, null);
});

test("a server that forbids retry is obeyed even for a failed payment", () => {
    const m = orderModel({ ...BASE, status: "AWAITING_PAYMENT", paidAt: null, canRetryPayment: false,
        payment: { paymentId: "p1", status: "FAILED", statusReason: "Declined (simulated)", receiptNumber: null } });
    assert.equal(m.canRetry, false);
    assert.equal(m.outcome, "waiting");
});

test("malformed orders degrade safely", () => {
    const m = orderModel(null);
    assert.equal(m.outcome, "unknown");
    assert.deepEqual(m.items, []);
    assert.equal(m.total, "—");
    assert.equal(m.canRetry, false);
});

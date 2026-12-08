// Unit tests for formatting and the session store (Milestone 3, F1). Run: node --test src/test/js/
import { test } from "node:test";
import assert from "node:assert/strict";
import { formatDateTime, formatMoney, orderStatus, paymentStatus, pluralize } from "../../main/resources/static/js/format.js";
import { createSessionStore } from "../../main/resources/static/js/session.js";

test("formatMoney formats the API's money strings without floating point", () => {
    assert.equal(formatMoney("4.50"), "$4.50");
    assert.equal(formatMoney("0.10"), "$0.10");
    assert.equal(formatMoney("16"), "$16.00");
    assert.equal(formatMoney("1234.5"), "$1,234.50");
    assert.equal(formatMoney("1000000.00"), "$1,000,000.00");
    assert.equal(formatMoney("007.20"), "$7.20");
    assert.equal(formatMoney("-3.00"), "-$3.00");
    assert.equal(formatMoney(4.5), "$4.50");
    assert.equal(formatMoney(null), "—");
    assert.equal(formatMoney("abc"), "—");
    assert.equal(formatMoney("1.234"), "—");
});

test("formatDateTime shows the zone-less server time as written", () => {
    assert.equal(formatDateTime("2026-11-24T03:44:20.856745906"), "24 Nov 2026, 3:44 am");
    assert.equal(formatDateTime("2026-01-05T12:00:00"), "5 Jan 2026, 12:00 pm");
    assert.equal(formatDateTime("2026-12-31T00:07"), "31 Dec 2026, 12:07 am");
    assert.equal(formatDateTime("2026-06-15T23:59:59"), "15 Jun 2026, 11:59 pm");
    assert.equal(formatDateTime(null), "—");
    assert.equal(formatDateTime("not a date"), "not a date");
});

test("status labels cover every documented order and payment status", () => {
    assert.deepEqual(orderStatus("AWAITING_PAYMENT"), { label: "Awaiting payment", tone: "warning" });
    assert.deepEqual(orderStatus("PAYMENT_PENDING"), { label: "Payment pending", tone: "pending" });
    assert.deepEqual(orderStatus("PAID"), { label: "Paid", tone: "success" });
    assert.deepEqual(orderStatus("READY_FOR_PICKUP"), { label: "Ready For Pickup", tone: "neutral" });
    for (const code of ["PENDING", "COMPLETED", "FAILED", "VOIDED", "PARTIALLY_REFUNDED", "REFUNDED"]) {
        assert.notEqual(paymentStatus(code).label, "Unknown", code);
    }
    assert.equal(paymentStatus("FAILED").tone, "danger");
    assert.equal(paymentStatus(undefined).label, "Unknown");
});

test("pluralize", () => {
    assert.equal(pluralize(1, "item"), "1 item");
    assert.equal(pluralize(3, "item"), "3 items");
});

function memoryStorage() {
    const map = new Map();
    return { getItem: (k) => (map.has(k) ? map.get(k) : null), setItem: (k, v) => map.set(k, String(v)), removeItem: (k) => map.delete(k), map };
}

test("session store saves, reads and clears the login", () => {
    const storage = memoryStorage();
    const store = createSessionStore(storage);
    assert.equal(store.isSignedIn(), false);
    store.save({ token: "t1", accountId: "a1", roles: ["CUSTOMER"], expiresAt: "2026-11-24T10:00:00" }, { displayName: "Jules" });
    assert.equal(store.getToken(), "t1");
    assert.equal(store.get().displayName, "Jules");
    assert.ok(storage.map.has("musecafe.session"));
    store.update({ displayName: "Jules J." });
    assert.equal(createSessionStore(storage).get().displayName, "Jules J.");
    store.clear();
    assert.equal(store.getToken(), null);
    assert.equal(storage.map.size, 0);
});

test("session store works in memory without storage", () => {
    const store = createSessionStore(null);
    store.save({ token: "t2" });
    assert.equal(store.getToken(), "t2");
    store.clear();
    assert.equal(store.isSignedIn(), false);
});

test("session store never throws on broken storage", () => {
    const broken = { getItem() { throw new Error("denied"); }, setItem() { throw new Error("quota"); }, removeItem() { throw new Error("denied"); } };
    const store = createSessionStore(broken);
    assert.doesNotThrow(() => store.save({ token: "t3" }));
    assert.equal(store.getToken(), null);
    assert.doesNotThrow(() => store.clear());
});

test("corrupt stored JSON reads as signed out", () => {
    const storage = memoryStorage();
    storage.setItem("musecafe.session", "{not json");
    assert.equal(createSessionStore(storage).isSignedIn(), false);
});

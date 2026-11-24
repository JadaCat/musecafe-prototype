// Dashboard view model (Milestone 3, F2). Run: node --test src/test/js/*.test.mjs
import { test } from "node:test";
import assert from "node:assert/strict";
import { MAX_RECENT_ORDERS, dashboardModel } from "../../main/resources/static/js/dashboard-model.js";

// Shape copied from docs/API-REFERENCE.md (GET /api/dashboard).
const FULL = {
    account: { customerId: "b678b470", name: "Jules Journey", email: "journey@example.com" },
    cart: { cartId: "c-1", itemCount: 3, subtotal: "12.50", allItemsOrderable: true },
    recentOrders: [
        { orderId: "8ae49504-195d", orderNumber: "MC-ORD-20261124-7EBD1999", status: "PAID", total: "16.00", placedAt: "2026-11-24T03:44:20.856745906", receiptNumber: "MC-20261124-5443A159" },
        { orderId: "o-2", orderNumber: "MC-ORD-20261123-AAAA0002", status: "AWAITING_PAYMENT", total: "4.50", placedAt: "2026-11-23T15:05:00", receiptNumber: null },
        { orderId: "o-3", orderNumber: "MC-ORD-20261122-AAAA0003", status: "PAYMENT_PENDING", total: "9.00", placedAt: "2026-11-22T09:00:00", receiptNumber: null },
    ],
};

test("dashboard rendering model: account, cart and orders", () => {
    const model = dashboardModel(FULL);
    assert.deepEqual(model.account, { name: "Jules Journey", firstName: "Jules", email: "journey@example.com" });
    assert.deepEqual(model.cart, { itemCount: 3, itemLabel: "3 items", subtotal: "$12.50", isEmpty: false, hasUnavailableItems: false });
    assert.equal(model.orders.length, 3);
    assert.deepEqual(model.orders[0], {
        id: "8ae49504-195d",
        number: "MC-ORD-20261124-7EBD1999",
        href: "/order.html?id=8ae49504-195d",
        placedAt: "24 Nov 2026, 3:44 am",
        placedAtIso: "2026-11-24T03:44:20",
        total: "$16.00",
        status: "PAID",
        statusLabel: "Paid",
        statusTone: "success",
        receiptNumber: "MC-20261124-5443A159",
    });
    assert.equal(model.orders[1].statusLabel, "Awaiting payment");
    assert.equal(model.orders[1].receiptNumber, null);
    assert.equal(model.orders[2].statusTone, "pending");
});

test("empty dashboard: empty cart and no orders", () => {
    const model = dashboardModel({
        account: { customerId: "c", name: "Fran Frontend", email: "fran@example.com" },
        cart: { cartId: null, itemCount: 0, subtotal: "0.00", allItemsOrderable: true },
        recentOrders: [],
    });
    assert.equal(model.cart.isEmpty, true);
    assert.equal(model.cart.itemLabel, "0 items");
    assert.equal(model.cart.subtotal, "$0.00");
    assert.equal(model.cart.hasUnavailableItems, false);
    assert.deepEqual(model.orders, []);
});

test("one item uses the singular; unavailable items are flagged", () => {
    const model = dashboardModel({ ...FULL, cart: { cartId: "c", itemCount: 1, subtotal: "0.00", allItemsOrderable: false } });
    assert.equal(model.cart.itemLabel, "1 item");
    assert.equal(model.cart.hasUnavailableItems, true);
});

test("at most five recent orders are shown", () => {
    const many = Array.from({ length: 8 }, (_, i) => ({ ...FULL.recentOrders[0], orderId: `o-${i}` }));
    assert.equal(dashboardModel({ ...FULL, recentOrders: many }).orders.length, MAX_RECENT_ORDERS);
    assert.equal(MAX_RECENT_ORDERS, 5);
});

test("order ids are URL-encoded in links", () => {
    const model = dashboardModel({ ...FULL, recentOrders: [{ ...FULL.recentOrders[0], orderId: "a/b?c" }] });
    assert.equal(model.orders[0].href, "/order.html?id=a%2Fb%3Fc");
});

test("missing or malformed data degrades safely", () => {
    const model = dashboardModel(null);
    assert.equal(model.account.name, "Muse Café customer");
    assert.equal(model.account.firstName, "there");
    assert.equal(model.cart.isEmpty, true);
    assert.deepEqual(model.orders, []);
    const odd = dashboardModel({ account: { name: "  " }, cart: { itemCount: -2 }, recentOrders: "nope" });
    assert.equal(odd.cart.itemCount, 0);
    assert.deepEqual(odd.orders, []);
    const unknown = dashboardModel({ ...FULL, recentOrders: [{ orderId: "x", status: "READY", total: null }] });
    assert.equal(unknown.orders[0].statusTone, "neutral");
    assert.equal(unknown.orders[0].total, "—");
});

// Cart data transformation, quantity validation and checkout eligibility (Milestone 3, F4).
// Run: node --test src/test/js/*.test.mjs
import { test } from "node:test";
import assert from "node:assert/strict";
import { MAX_QUANTITY, cartModel, changeMessage, checkoutEligibility, parseQuantity } from "../../main/resources/static/js/cart-model.js";

// Cart view as documented in docs/API-REFERENCE.md (CartView).
const VIEW = {
    cartId: "b7327516",
    items: [
        { menuItemId: "id-cap", name: "Cappuccino", categoryName: "Coffee", unitPrice: "4.50", quantity: 2, lineTotal: "9.00", orderable: true },
        { menuItemId: "id-cro", name: "Butter Croissant", categoryName: "Bakery", unitPrice: "3.50", quantity: 2, lineTotal: "7.00", orderable: true },
    ],
    itemCount: 4,
    subtotal: "16.00",
    allItemsOrderable: true,
};
const WITH_UNAVAILABLE = {
    ...VIEW,
    items: [...VIEW.items, { menuItemId: "id-cb", name: "Cold Brew", categoryName: "Coffee", unitPrice: "4.25", quantity: 1, lineTotal: "4.25", orderable: false }],
    itemCount: 5,
    subtotal: "16.00",
    allItemsOrderable: false,
};

test("cart transformation: lines, counts and server money, formatted only", () => {
    const model = cartModel(VIEW);
    assert.equal(model.cartId, "b7327516");
    assert.deepEqual(model.lines[0], {
        id: "id-cap", name: "Cappuccino", category: "Coffee", unitPrice: "$4.50", quantity: 2, lineTotal: "$9.00",
        orderable: true, canIncrease: true, canDecrease: true,
    });
    assert.equal(model.itemCount, 4);
    assert.equal(model.itemLabel, "4 items");
    assert.equal(model.subtotal, "$16.00");
    assert.equal(model.isEmpty, false);
    assert.equal(model.hasUnavailable, false);
    assert.deepEqual(model.lines.map((l) => l.name), ["Cappuccino", "Butter Croissant"], "server order kept");
});

test("subtotal is the server's, never re-added in the browser", () => {
    // Deliberately inconsistent numbers: the page must show what the server says.
    const model = cartModel({ ...VIEW, subtotal: "99.99" });
    assert.equal(model.subtotal, "$99.99");
    assert.equal(cartModel({ ...VIEW, subtotal: "0.10" }).subtotal, "$0.10");
});

test("empty cart (no cart yet: cartId null)", () => {
    const model = cartModel({ cartId: null, items: [], itemCount: 0, subtotal: "0.00", allItemsOrderable: true });
    assert.equal(model.isEmpty, true);
    assert.equal(model.itemLabel, "0 items");
    assert.equal(model.subtotal, "$0.00");
    assert.deepEqual(model.checkout, { allowed: false, reason: "Your cart is empty. Add something from the menu to check out." });
});

test("malformed responses degrade to an empty cart", () => {
    for (const value of [null, undefined, {}, { items: "nope" }, { items: [null, { name: "no id" }] }]) {
        const model = cartModel(value);
        assert.equal(model.isEmpty, true);
        assert.equal(model.checkout.allowed, false);
    }
});

test("unavailable lines: flagged, can be lowered or removed but not raised", () => {
    const model = cartModel(WITH_UNAVAILABLE);
    assert.equal(model.hasUnavailable, true);
    assert.deepEqual(model.unavailable.map((l) => l.name), ["Cold Brew"]);
    const coldBrew = model.lines[2];
    assert.equal(coldBrew.orderable, false);
    assert.equal(coldBrew.canIncrease, false);
    assert.equal(coldBrew.canDecrease, true);
    assert.equal(coldBrew.lineTotal, "$4.25", "line total still shown");
    assert.equal(model.subtotal, "$16.00", "server subtotal excludes it");
});

test("allItemsOrderable=false alone also blocks checkout", () => {
    assert.equal(cartModel({ ...VIEW, allItemsOrderable: false }).hasUnavailable, true);
});

test("checkout eligibility", () => {
    assert.deepEqual(cartModel(VIEW).checkout, { allowed: true, reason: null });
    assert.deepEqual(cartModel(WITH_UNAVAILABLE).checkout, {
        allowed: false,
        reason: "Some items are no longer available: Cold Brew. Remove it to check out.",
    });
    const two = cartModel({ ...WITH_UNAVAILABLE, items: WITH_UNAVAILABLE.items.map((i) => ({ ...i, orderable: false })) });
    assert.match(two.checkout.reason, /Cappuccino, Butter Croissant, Cold Brew\. Remove them/);
    assert.equal(checkoutEligibility(null).allowed, false);
});

test("the 99 limit disables increase", () => {
    const model = cartModel({ ...VIEW, items: [{ ...VIEW.items[0], quantity: MAX_QUANTITY }] });
    assert.equal(model.lines[0].canIncrease, false);
    assert.equal(model.lines[0].canDecrease, true);
});

test("quantity validation: whole numbers 0–99", () => {
    assert.deepEqual(parseQuantity("3"), { ok: true, value: 3 });
    assert.deepEqual(parseQuantity(" 12 "), { ok: true, value: 12 });
    assert.deepEqual(parseQuantity("0"), { ok: true, value: 0 });
    assert.deepEqual(parseQuantity("99"), { ok: true, value: 99 });
    assert.deepEqual(parseQuantity(7), { ok: true, value: 7 });
    assert.match(parseQuantity("100").error, /at most 99/);
    assert.match(parseQuantity("").error, /from 0 to 99/);
    for (const bad of ["-1", "1.5", "2e1", "abc", "1 2", "+3", "0x5", null, undefined]) {
        assert.equal(parseQuantity(bad).ok, false, String(bad));
    }
});

test("feedback messages are worded from the server's new cart", () => {
    const before = cartModel(VIEW);
    const afterUpdate = cartModel({ ...VIEW, items: [{ ...VIEW.items[0], quantity: 3, lineTotal: "13.50" }, VIEW.items[1]], itemCount: 5 });
    assert.equal(changeMessage("updated", before.lines[0], afterUpdate), "Cappuccino quantity updated to 3. Your cart now has 5 items.");
    const afterRemove = cartModel({ ...VIEW, items: [VIEW.items[1]], itemCount: 2 });
    assert.equal(changeMessage("removed", before.lines[0], afterRemove), "Cappuccino was removed from your cart. Your cart now has 2 items.");
    assert.equal(changeMessage("updated", before.lines[0], afterRemove), "Cappuccino was removed from your cart. Your cart now has 2 items.");
    assert.equal(changeMessage("cleared", null, cartModel({ items: [] })), "Your cart has been cleared.");
});

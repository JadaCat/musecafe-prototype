// Cart editing: quantity updates, removal, clearing, errors and one request at a time (Milestone 3, F4).
// Run: node --test src/test/js/*.test.mjs
import { test } from "node:test";
import assert from "node:assert/strict";
import { createCartEditor } from "../../main/resources/static/js/cart-editor.js";
import { cartModel } from "../../main/resources/static/js/cart-model.js";
import { createApiClient, createEndpoints } from "../../main/resources/static/js/api.js";
import { createSessionStore } from "../../main/resources/static/js/session.js";

const LINE = (overrides = {}) => ({ menuItemId: "id-cap", name: "Cappuccino", categoryName: "Coffee", unitPrice: "4.50", quantity: 2, lineTotal: "9.00", orderable: true, ...overrides });
const VIEW = (items, extra = {}) => ({ cartId: "c-1", items, itemCount: items.reduce((s, i) => s + i.quantity, 0), subtotal: "9.00", allItemsOrderable: items.every((i) => i.orderable), ...extra });
const EMPTY = { cartId: "c-1", items: [], itemCount: 0, subtotal: "0.00", allItemsOrderable: true };

/** The real API client over a scripted fetch, so requests are checked end to end through api.js. */
function setUp(respond) {
    const calls = [];
    const session = createSessionStore(null);
    session.save({ token: "tok-1" });
    const unauthorized = [];
    const fetch = async (url, init) => {
        calls.push({ key: `${init.method} ${url}`, body: init.body ? JSON.parse(init.body) : undefined, headers: init.headers });
        const result = await respond(calls.at(-1));
        if (result === "network") throw new TypeError("Failed to fetch");
        return new Response(JSON.stringify(result.body), { status: result.status ?? 200 });
    };
    const api = createEndpoints(createApiClient({ fetch, tokenStore: session, onUnauthorized: (e) => unauthorized.push(e) }));
    return { editor: createCartEditor({ api }), calls, session, unauthorized };
}
const line = (raw = LINE()) => cartModel(VIEW([raw])).lines[0];
const ok = (view) => ({ body: { data: view } });
const err = (status, message) => ({ status, body: { error: { status, message } } });

test("increase sends PUT with quantity + 1 and uses the server's cart", async () => {
    const { editor, calls } = setUp(() => ok(VIEW([LINE({ quantity: 3, lineTotal: "13.50" })], { subtotal: "13.50" })));
    const result = await editor.increase(line());
    assert.equal(result.status, "updated");
    assert.deepEqual(calls.map((c) => c.key), ["PUT /api/cart/items/id-cap"]);
    assert.deepEqual(calls[0].body, { quantity: 3 });
    assert.equal(calls[0].headers.Authorization, "Bearer tok-1");
    assert.equal(result.cart.lines[0].quantity, 3);
    assert.equal(result.cart.subtotal, "$13.50");
    assert.equal(result.message, "Cappuccino quantity updated to 3. Your cart now has 3 items.");
});

test("decrease sends quantity - 1; from 1 it removes the line (quantity 0)", async () => {
    const { editor, calls } = setUp((c) => (c.body.quantity === 0 ? ok(EMPTY) : ok(VIEW([LINE({ quantity: 1 })]))));
    assert.equal((await editor.decrease(line())).status, "updated");
    assert.deepEqual(calls[0].body, { quantity: 1 });
    const removed = await editor.decrease(line(LINE({ quantity: 1 })));
    assert.equal(removed.status, "removed");
    assert.deepEqual(calls[1].body, { quantity: 0 });
    assert.equal(removed.cart.isEmpty, true);
    assert.match(removed.message, /Cappuccino was removed/);
});

test("typed quantities: valid values are sent, 0 removes, invalid ones are never sent", async () => {
    const { editor, calls } = setUp((c) => ok(c.body.quantity === 0 ? EMPTY : VIEW([LINE({ quantity: c.body.quantity })])));
    assert.equal((await editor.setQuantity(line(), "7")).status, "updated");
    assert.deepEqual(calls.at(-1).body, { quantity: 7 });
    assert.equal((await editor.setQuantity(line(), "0")).status, "removed");
    for (const bad of ["", "abc", "-1", "2.5", "100"]) {
        const result = await editor.setQuantity(line(), bad);
        assert.equal(result.status, "invalid", bad);
    }
    assert.equal(calls.length, 2, "no request for invalid input");
    assert.equal((await editor.setQuantity(line(), "2")).status, "unchanged");
    assert.equal(calls.length, 2, "no request when nothing changes");
});

test("the 99 limit is respected without a request", async () => {
    const { editor, calls } = setUp(() => ok(EMPTY));
    const full = line(LINE({ quantity: 99, lineTotal: "445.50" }));
    const result = await editor.increase(full);
    assert.equal(result.status, "invalid");
    assert.match(result.message, /at most 99/);
    assert.equal(calls.length, 0);
});

test("remove uses DELETE /api/cart/items/{id}", async () => {
    const { editor, calls } = setUp(() => ok(EMPTY));
    const result = await editor.remove(line());
    assert.deepEqual(calls.map((c) => c.key), ["DELETE /api/cart/items/id-cap"]);
    assert.equal(result.status, "removed");
    assert.equal(result.message, "Cappuccino was removed from your cart. Your cart now has 0 items.");
});

test("clear uses DELETE /api/cart and reports an empty cart", async () => {
    const { editor, calls } = setUp(() => ok({ ...EMPTY, cartId: "c-1" }));
    const result = await editor.clear();
    assert.deepEqual(calls.map((c) => c.key), ["DELETE /api/cart"]);
    assert.equal(result.status, "cleared");
    assert.equal(result.cart.isEmpty, true);
    assert.equal(result.message, "Your cart has been cleared.");
});

test("unavailable lines: raising is refused locally, lowering and removing are sent", async () => {
    const { editor, calls } = setUp((c) => ok(c.key.startsWith("DELETE") || c.body?.quantity === 0 ? EMPTY : VIEW([LINE({ quantity: 1, orderable: false })])));
    const gone = line(LINE({ orderable: false }));
    const raise = await editor.increase(gone);
    assert.equal(raise.status, "invalid");
    assert.match(raise.message, /can only be lowered or removed/);
    assert.equal((await editor.setQuantity(gone, "5")).status, "invalid");
    assert.equal(calls.length, 0);
    assert.equal((await editor.decrease(gone)).status, "updated");
    assert.equal((await editor.remove(gone)).status, "removed");
    assert.deepEqual(calls.map((c) => c.key), ["PUT /api/cart/items/id-cap", "DELETE /api/cart/items/id-cap"]);
});

test("one request at a time: concurrent actions are refused as busy", async () => {
    let release;
    const gate = new Promise((resolve) => { release = resolve; });
    const { editor, calls } = setUp(async () => { await gate; return ok(VIEW([LINE({ quantity: 3 })])); });
    const first = editor.increase(line());
    assert.equal(editor.isBusy(), true);
    assert.equal((await editor.increase(line())).status, "busy");
    assert.equal((await editor.remove(line())).status, "busy");
    assert.equal((await editor.clear()).status, "busy");
    release();
    assert.equal((await first).status, "updated");
    assert.equal(calls.length, 1);
    assert.equal(editor.isBusy(), false);
});

test("the busy flag is released after a failure", async () => {
    const { editor } = setUp(() => "network");
    await editor.increase(line());
    assert.equal(editor.isBusy(), false);
});

test("API errors: 404 and 409 ask for a refresh, others leave the cart unchanged", async () => {
    const notInCart = await setUp(() => err(404, "CartItem not found: id-cap")).editor.increase(line());
    assert.equal(notInCart.status, "refresh");
    assert.match(notInCart.message, /no longer in your cart/);
    const conflict = await setUp(() => err(409, "Menu item is not available; its quantity can only be lowered")).editor.increase(line());
    assert.equal(conflict.status, "refresh");
    assert.match(conflict.message, /can only be lowered or removed/);
    const network = await setUp(() => "network").editor.remove(line());
    assert.equal(network.status, "error");
    assert.match(network.message, /couldn't reach Muse Café/);
    const server = await setUp(() => err(500, "Internal server error")).editor.clear();
    assert.equal(server.status, "error");
    assert.match(server.message, /wasn't changed/);
    const bad = await setUp(() => err(400, "Quantity must be between 0 and 99: 120")).editor.setQuantity(line(), "50");
    assert.equal(bad.message, "Quantity must be between 0 and 99: 120");
    const staff = await setUp(() => err(403, "Requires one of the roles [CUSTOMER]")).editor.clear();
    assert.match(staff.message, /Only customer accounts/);
});

test("401: the session is cleared and the page is told (layout.js redirects)", async () => {
    const { editor, session, unauthorized } = setUp(() => err(401, "Authentication required"));
    assert.equal((await editor.remove(line())).status, "unauthorized");
    assert.equal(session.isSignedIn(), false);
    assert.equal(unauthorized.length, 1);
});

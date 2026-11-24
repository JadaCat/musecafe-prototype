// Add-to-cart behaviour (Milestone 3, F3). Run: node --test src/test/js/*.test.mjs
import { test } from "node:test";
import assert from "node:assert/strict";
import { createAddToCart } from "../../main/resources/static/js/cart-actions.js";
import { ApiError, createApiClient, createEndpoints } from "../../main/resources/static/js/api.js";
import { createSessionStore } from "../../main/resources/static/js/session.js";

const LATTE = { id: "id-latte", name: "Latte", price: "$4.25", category: "Coffee", orderable: true };
const PSL = { id: "id-psl", name: "Pumpkin Spice Latte", price: "$5.25", category: "Tea", orderable: false };
const CART = { cartId: "c-1", items: [], itemCount: 3, subtotal: "12.75", allItemsOrderable: true };

/** The real API client over a scripted fetch, a signed-in or signed-out session and a recorded navigate(). */
function setUp({ signedIn = true, respond = () => ({ body: { data: CART } }) } = {}) {
    const calls = [];
    const navigations = [];
    const session = createSessionStore(null);
    if (signedIn) session.save({ token: "tok-1", accountId: "a-1", roles: ["CUSTOMER"] });
    const fetch = async (url, init) => {
        calls.push({ url, init, body: init.body ? JSON.parse(init.body) : undefined });
        const result = await respond(calls.length);
        if (result === "network") throw new TypeError("Failed to fetch");
        return new Response(JSON.stringify(result.body), { status: result.status ?? 200 });
    };
    const api = createEndpoints(createApiClient({ fetch, tokenStore: session }));
    const cart = createAddToCart({
        api,
        session,
        navigate: (url) => navigations.push(url),
        returnTo: (item) => `/menu.html?category=coffee#item-${item.id}`,
    });
    return { cart, calls, navigations, session };
}

const error = (status, message) => ({ status, body: { error: { status, message } } });

test("adds one unit through the cart API and reports the new cart size", async () => {
    const { cart, calls } = setUp();
    const result = await cart.add(LATTE);
    assert.deepEqual(result, { status: "added", item: LATTE, itemCount: 3, subtotal: "12.75" });
    assert.equal(calls.length, 1);
    assert.equal(calls[0].url, "/api/cart/items");
    assert.equal(calls[0].init.method, "POST");
    assert.deepEqual(calls[0].body, { menuItemId: "id-latte", quantity: 1 });
    assert.equal(calls[0].init.headers.Authorization, "Bearer tok-1");
});

test("unavailable items are never sent to the API", async () => {
    const { cart, calls, navigations } = setUp();
    const result = await cart.add(PSL);
    assert.equal(result.status, "unavailable");
    assert.match(result.message, /currently unavailable/);
    assert.equal(calls.length, 0);
    assert.equal(navigations.length, 0);
});

test("unavailable items are refused even when signed out (no redirect)", async () => {
    const { cart, calls, navigations } = setUp({ signedIn: false });
    assert.equal((await cart.add(PSL)).status, "unavailable");
    assert.equal(calls.length + navigations.length, 0);
});

test("signed out: redirect to login, returning to the menu item; no API call", async () => {
    const { cart, calls, navigations } = setUp({ signedIn: false });
    const result = await cart.add(LATTE);
    assert.equal(result.status, "redirect");
    assert.equal(calls.length, 0);
    assert.deepEqual(navigations, ["/login.html?next=%2Fmenu.html%3Fcategory%3Dcoffee%23item-id-latte"]);
    assert.equal(decodeURIComponent(navigations[0].split("next=")[1]), "/menu.html?category=coffee#item-id-latte");
});

test("expired session (401): back to login with the expired flag and the return destination", async () => {
    const { cart, navigations, session } = setUp({ respond: () => error(401, "Authentication required") });
    const result = await cart.add(LATTE);
    assert.equal(result.status, "redirect");
    assert.equal(navigations[0], "/login.html?next=%2Fmenu.html%3Fcategory%3Dcoffee%23item-id-latte&expired=1");
    assert.equal(session.isSignedIn(), false, "the API client cleared the stale session");
});

test("duplicate clicks while a request is running send one request", async () => {
    let release;
    const gate = new Promise((resolve) => { release = resolve; });
    const { cart, calls } = setUp({ respond: async () => { await gate; return { body: { data: CART } }; } });
    const first = cart.add(LATTE);
    assert.equal(cart.isPending("id-latte"), true);
    const second = await cart.add(LATTE);
    const third = await cart.add(LATTE);
    assert.equal(second.status, "busy");
    assert.equal(third.status, "busy");
    release();
    assert.equal((await first).status, "added");
    assert.equal(calls.length, 1);
    assert.equal(cart.isPending("id-latte"), false);
    assert.equal((await cart.add(LATTE)).status, "added", "a later click works again");
    assert.equal(calls.length, 2);
});

test("different items can be added at the same time", async () => {
    let release;
    const gate = new Promise((resolve) => { release = resolve; });
    const { cart, calls } = setUp({ respond: async () => { await gate; return { body: { data: CART } }; } });
    const a = cart.add(LATTE);
    const b = cart.add({ ...LATTE, id: "id-mocha", name: "Mocha" });
    release();
    assert.deepEqual([(await a).status, (await b).status], ["added", "added"]);
    assert.equal(calls.length, 2);
});

test("the pending flag is released after a failure", async () => {
    const { cart } = setUp({ respond: () => "network" });
    await cart.add(LATTE);
    assert.equal(cart.isPending("id-latte"), false);
});

test("409 (became unavailable) and 404 (no longer on the menu) mark the item unavailable", async () => {
    const conflict = await setUp({ respond: () => error(409, "Menu item is not available: Latte") }).cart.add(LATTE);
    assert.equal(conflict.status, "unavailable");
    assert.match(conflict.message, /just become unavailable/);
    const missing = await setUp({ respond: () => error(404, "MenuItem not found: id-latte") }).cart.add(LATTE);
    assert.equal(missing.status, "unavailable");
    assert.match(missing.message, /no longer on the menu/);
});

test("API errors: network, server, staff account and quantity limit", async () => {
    const network = await setUp({ respond: () => "network" }).cart.add(LATTE);
    assert.equal(network.status, "error");
    assert.match(network.message, /couldn't reach Muse Café/);
    const server = await setUp({ respond: () => error(500, "Internal server error") }).cart.add(LATTE);
    assert.equal(server.status, "error");
    assert.match(server.message, /Latte wasn't added/);
    const staff = await setUp({ respond: () => error(403, "Requires one of the roles [CUSTOMER]") }).cart.add(LATTE);
    assert.match(staff.message, /Only customer accounts/);
    const full = await setUp({ respond: () => error(400, "A cart line can hold at most 99 of an item") }).cart.add(LATTE);
    assert.equal(full.message, "A cart line can hold at most 99 of an item");
});

test("errors never throw out of add()", async () => {
    const cart = createAddToCart({
        api: { addToCart: async () => { throw new ApiError(500, "boom"); } },
        session: { isSignedIn: () => true },
        navigate: () => {},
        returnTo: () => "/menu.html",
    });
    assert.equal((await cart.add(LATTE)).status, "error");
    assert.equal((await cart.add(null)).status, "error");
});

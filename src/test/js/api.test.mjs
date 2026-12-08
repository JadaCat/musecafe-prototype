// Unit tests for the Muse Café API client (Milestone 3, F1). Run: node --test src/test/js/
import { test } from "node:test";
import assert from "node:assert/strict";
import { ApiError, createApiClient, createEndpoints } from "../../main/resources/static/js/api.js";

function tokenStore(token = null) {
    return { token, cleared: 0, getToken() { return this.token; }, clear() { this.token = null; this.cleared++; } };
}

function fakeFetch(...responses) {
    const calls = [];
    const fn = async (url, init) => {
        calls.push({ url, init });
        const next = responses.shift();
        if (next instanceof Error) throw next;
        const { status = 200, body = "" } = next;
        return new Response(typeof body === "string" ? body : JSON.stringify(body), { status });
    };
    fn.calls = calls;
    return fn;
}

test("GET unwraps the data envelope and prefixes /api", async () => {
    const fetch = fakeFetch({ body: { data: [{ name: "Cappuccino", price: "4.50" }] } });
    const client = createApiClient({ fetch, tokenStore: tokenStore() });
    assert.deepEqual(await client.get("/menu"), [{ name: "Cappuccino", price: "4.50" }]);
    assert.equal(fetch.calls[0].url, "/api/menu");
    assert.equal(fetch.calls[0].init.method, "GET");
    assert.equal(fetch.calls[0].init.body, undefined);
    assert.equal(fetch.calls[0].init.headers.Accept, "application/json");
    assert.equal(fetch.calls[0].init.headers["Content-Type"], undefined);
});

test("money strings keep their trailing zeros", async () => {
    const client = createApiClient({ fetch: fakeFetch({ body: '{"data":{"subtotal":"4.50"}}' }), tokenStore: tokenStore() });
    assert.equal((await client.get("/cart")).subtotal, "4.50");
});

test("sends the bearer token when one is stored", async () => {
    const fetch = fakeFetch({ body: { data: { ok: true } } });
    await createApiClient({ fetch, tokenStore: tokenStore("abc123") }).get("/me");
    assert.equal(fetch.calls[0].init.headers.Authorization, "Bearer abc123");
});

test("auth:false never sends the token", async () => {
    const fetch = fakeFetch({ body: { data: null } });
    await createApiClient({ fetch, tokenStore: tokenStore("abc123") }).post("/auth/login", { email: "a", password: "b" }, { auth: false });
    assert.equal(fetch.calls[0].init.headers.Authorization, undefined);
});

test("POST serialises JSON and merges extra headers", async () => {
    const fetch = fakeFetch({ body: { data: { orderId: "o1" } } });
    const api = createEndpoints(createApiClient({ fetch, tokenStore: tokenStore("t") }));
    await api.checkout("tok_visa", "key-1");
    const { url, init } = fetch.calls[0];
    assert.equal(url, "/api/checkout");
    assert.equal(init.method, "POST");
    assert.equal(init.headers["Content-Type"], "application/json");
    assert.equal(init.headers["Idempotency-Key"], "key-1");
    assert.deepEqual(JSON.parse(init.body), { cardToken: "tok_visa" });
});

test("an empty success body resolves to null", async () => {
    const client = createApiClient({ fetch: fakeFetch({ status: 200, body: "" }), tokenStore: tokenStore("t") });
    assert.equal(await client.post("/auth/logout"), null);
});

test("an error envelope becomes an ApiError with the backend's message", async () => {
    const client = createApiClient({
        fetch: fakeFetch({ status: 409, body: { error: { status: 409, message: "Menu item is not available: Scone" } } }),
        tokenStore: tokenStore("t"),
    });
    await assert.rejects(client.post("/cart/items", { menuItemId: "x" }), (error) => {
        assert.ok(error instanceof ApiError);
        assert.equal(error.status, 409);
        assert.equal(error.message, "Menu item is not available: Scone");
        assert.ok(error.isConflict);
        return true;
    });
});

test("a non-JSON error gets a friendly fallback message", async () => {
    const client = createApiClient({ fetch: fakeFetch({ status: 502, body: "<html>Bad gateway</html>" }), tokenStore: tokenStore() });
    await assert.rejects(client.get("/menu"), (error) => error.status === 502 && error.isServer && /our side/.test(error.message));
});

test("a network failure becomes ApiError status 0", async () => {
    const client = createApiClient({ fetch: fakeFetch(new TypeError("Failed to fetch")), tokenStore: tokenStore() });
    await assert.rejects(client.get("/menu"), (error) => error.status === 0 && error.isNetwork && error.cause instanceof TypeError);
});

test("an abort is passed through unchanged", async () => {
    const abort = new DOMException("aborted", "AbortError");
    const client = createApiClient({ fetch: fakeFetch(abort), tokenStore: tokenStore() });
    await assert.rejects(client.get("/menu"), (error) => error === abort);
});

test("a success response that is not JSON is an error, not silent data", async () => {
    const client = createApiClient({ fetch: fakeFetch({ status: 200, body: "<!doctype html>" }), tokenStore: tokenStore() });
    await assert.rejects(client.get("/menu"), (error) => error instanceof ApiError && error.status === 0);
});

test("401 with a token clears the session and calls onUnauthorized", async () => {
    const store = tokenStore("expired");
    const seen = [];
    const client = createApiClient({
        fetch: fakeFetch({ status: 401, body: { error: { status: 401, message: "Authentication required" } } }),
        tokenStore: store,
        onUnauthorized: (error) => seen.push(error),
    });
    await assert.rejects(client.get("/me"), (error) => error.isUnauthorized);
    assert.equal(store.token, null);
    assert.equal(store.cleared, 1);
    assert.equal(seen.length, 1);
    assert.equal(seen[0].status, 401);
});

test("401 from login (no token) does not fire onUnauthorized", async () => {
    const store = tokenStore();
    let fired = false;
    const api = createEndpoints(createApiClient({
        fetch: fakeFetch({ status: 401, body: { error: { status: 401, message: "Invalid email or password" } } }),
        tokenStore: store,
        onUnauthorized: () => { fired = true; },
    }));
    await assert.rejects(api.login("a@example.com", "wrong"), (error) => error.message === "Invalid email or password");
    assert.equal(fired, false);
    assert.equal(store.cleared, 0);
});

test("endpoint helpers use the documented paths and methods", async () => {
    const expected = [
        ["register", [{ email: "e" }], "POST", "/api/accounts"],
        ["login", ["e", "p"], "POST", "/api/auth/login"],
        ["logout", [], "POST", "/api/auth/logout"],
        ["me", [], "GET", "/api/me"],
        ["dashboard", [], "GET", "/api/dashboard"],
        ["menu", [], "GET", "/api/menu"],
        ["cart", [], "GET", "/api/cart"],
        ["addToCart", ["m1", 2], "POST", "/api/cart/items"],
        ["setCartQuantity", ["m1", 3], "PUT", "/api/cart/items/m1"],
        ["removeFromCart", ["m/1"], "DELETE", "/api/cart/items/m%2F1"],
        ["clearCart", [], "DELETE", "/api/cart"],
        ["pay", ["o1", "tok_visa"], "POST", "/api/orders/o1/payment"],
        ["order", ["o1"], "GET", "/api/orders/o1"],
        ["orders", [], "GET", "/api/orders"],
    ];
    for (const [name, args, method, url] of expected) {
        const fetch = fakeFetch({ body: { data: null } });
        await createEndpoints(createApiClient({ fetch, tokenStore: tokenStore("t") }))[name](...args);
        assert.equal(fetch.calls[0].init.method, method, name);
        assert.equal(fetch.calls[0].url, url, name);
    }
});

test("public endpoints do not send the token", async () => {
    for (const name of ["menu", "register", "login"]) {
        const fetch = fakeFetch({ body: { data: null } });
        await createEndpoints(createApiClient({ fetch, tokenStore: tokenStore("t") }))[name]({}, "");
        assert.equal(fetch.calls[0].init.headers.Authorization, undefined, name);
    }
});

test("createApiClient requires a fetch function", () => {
    assert.throws(() => createApiClient({ tokenStore: tokenStore() }), TypeError);
});

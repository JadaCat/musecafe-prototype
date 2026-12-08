// Idempotency keys and checkout attempts (Milestone 3, F5). Run: node --test src/test/js/*.test.mjs
import { test } from "node:test";
import assert from "node:assert/strict";
import { IDEMPOTENCY_KEY_PATTERN, createAttemptStore, newIdempotencyKey } from "../../main/resources/static/js/checkout-attempt.js";

function memoryStorage() {
    const map = new Map();
    return { getItem: (k) => (map.has(k) ? map.get(k) : null), setItem: (k, v) => map.set(k, String(v)), removeItem: (k) => map.delete(k), map };
}

test("generated keys match the backend's Idempotency-Key rule and are unique", () => {
    const keys = new Set(Array.from({ length: 500 }, () => newIdempotencyKey()));
    assert.equal(keys.size, 500);
    for (const key of keys) {
        assert.match(key, IDEMPOTENCY_KEY_PATTERN);
        assert.ok(key.length <= 100);
        assert.ok(key.startsWith("checkout-"));
    }
});

test("key generation works without randomUUID (insecure contexts) and fails loudly without randomness", () => {
    const key = newIdempotencyKey({ getRandomValues: (a) => { a.fill(171); return a; } });
    assert.equal(key, `checkout-${"ab".repeat(16)}`);
    assert.throws(() => newIdempotencyKey({}), /secure random/);
});

test("an attempt is stored before sending and survives a 'refresh' (new store, same storage)", () => {
    const storage = memoryStorage();
    const first = createAttemptStore(storage, { newKey: () => "checkout-key-1", now: () => 1000 });
    const attempt = first.start("acct-1", "tok_visa");
    assert.deepEqual(attempt, { key: "checkout-key-1", cardToken: "tok_visa", accountId: "acct-1", startedAt: 1000 });
    const afterRefresh = createAttemptStore(storage, { newKey: () => "checkout-key-2" });
    assert.deepEqual(afterRefresh.get("acct-1"), attempt, "same key after a refresh");
});

test("clear() forgets the attempt so the next purchase gets a new key", () => {
    const storage = memoryStorage();
    let n = 0;
    const store = createAttemptStore(storage, { newKey: () => `checkout-key-${++n}` });
    store.start("acct-1", "tok_visa");
    store.clear();
    assert.equal(store.get("acct-1"), null);
    assert.equal(store.start("acct-1", "tok_visa").key, "checkout-key-2");
});

test("another account's attempt is never used (and is discarded)", () => {
    const storage = memoryStorage();
    createAttemptStore(storage, { newKey: () => "checkout-a" }).start("acct-1", "tok_visa");
    const store = createAttemptStore(storage);
    assert.equal(store.get("acct-2"), null);
    assert.equal(storage.map.size, 0);
});

test("corrupt or tampered attempts are discarded", () => {
    for (const raw of ["{nope", JSON.stringify({ key: "bad key!", cardToken: "tok_visa", accountId: "a" }), JSON.stringify({ key: "checkout-x", accountId: "a" })]) {
        const storage = memoryStorage();
        storage.setItem("musecafe.checkout-attempt", raw);
        assert.equal(createAttemptStore(storage).get("a"), null, raw);
    }
});

test("works in memory when storage is unavailable or throws", () => {
    const memoryOnly = createAttemptStore(null, { newKey: () => "checkout-m" });
    memoryOnly.start("a", "tok_visa");
    assert.equal(memoryOnly.get("a").key, "checkout-m");
    const broken = { getItem() { throw new Error("denied"); }, setItem() { throw new Error("quota"); }, removeItem() { throw new Error("denied"); } };
    const store = createAttemptStore(broken, { newKey: () => "checkout-b" });
    assert.doesNotThrow(() => store.start("a", "tok_visa"));
    assert.equal(store.get("a").key, "checkout-b");
    assert.doesNotThrow(() => store.clear());
});

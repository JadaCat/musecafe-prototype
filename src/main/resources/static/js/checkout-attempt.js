/**
 * Muse Café checkout attempts and idempotency keys (Milestone 3, F5). No DOM; storage is injected so it is
 * unit-tested in Node.
 *
 * Backend rules (OrderServiceImpl, docs/API-REFERENCE.md): POST /api/checkout needs an Idempotency-Key header of
 * 1–100 characters [A-Za-z0-9._:-]. The key is recorded only together with the order it creates. Repeating the request
 * with the same key returns that order (even once the cart is empty) and starts a payment only if none was ever
 * attempted; it never retries a declined or pending payment. A refused checkout (400, or 409 for an empty cart or
 * unavailable items) rolls back and records nothing.
 *
 * So the website saves the attempt {key, cardToken, accountId} in sessionStorage *before* sending, keeps it while the
 * outcome is unknown (network failure, timeout, 5xx, 401, "in progress" 409, a refresh mid-request) and clears it only
 * once the answer is definite: an order came back, or the checkout was refused before anything was written.
 * Resending the stored attempt is always safe: it returns the existing order or places the order exactly once.
 */

export const IDEMPOTENCY_KEY_PATTERN = /^[A-Za-z0-9._:-]{1,100}$/;
const STORAGE_KEY = "musecafe.checkout-attempt";

/** A new key, e.g. "checkout-3f0c…". Works in insecure contexts too (getRandomValues, not only randomUUID). */
export function newIdempotencyKey(cryptoImpl = globalThis.crypto) {
    let id;
    if (cryptoImpl && typeof cryptoImpl.randomUUID === "function") {
        id = cryptoImpl.randomUUID();
    } else if (cryptoImpl && typeof cryptoImpl.getRandomValues === "function") {
        const bytes = cryptoImpl.getRandomValues(new Uint8Array(16));
        id = [...bytes].map((b) => b.toString(16).padStart(2, "0")).join("");
    } else {
        throw new Error("No secure random source is available to create a checkout key.");
    }
    const key = `checkout-${id}`;
    if (!IDEMPOTENCY_KEY_PATTERN.test(key)) throw new Error("Generated an invalid checkout key.");
    return key;
}

/**
 * @param {Storage|null} storage sessionStorage (tab-scoped, survives refreshes) or null for memory only
 * @param {{now?: () => number, newKey?: () => string}} [options]
 */
export function createAttemptStore(storage, { now = () => Date.now(), newKey = () => newIdempotencyKey() } = {}) {
    let memory = null;

    function read() {
        if (!storage) return memory;
        try {
            const raw = storage.getItem(STORAGE_KEY);
            return raw ? JSON.parse(raw) : null;
        } catch {
            return memory;
        }
    }

    function write(value) {
        memory = value;
        if (!storage) return;
        try {
            if (value === null) storage.removeItem(STORAGE_KEY);
            else storage.setItem(STORAGE_KEY, JSON.stringify(value));
        } catch {
            /* memory copy still holds it for this page */
        }
    }

    function isValid(attempt, accountId) {
        return Boolean(
            attempt &&
                typeof attempt.key === "string" &&
                IDEMPOTENCY_KEY_PATTERN.test(attempt.key) &&
                typeof attempt.cardToken === "string" &&
                attempt.cardToken &&
                attempt.accountId === accountId,
        );
    }

    return {
        /** The unfinished attempt of this account, or null. Another account's attempt is discarded. */
        get(accountId) {
            const attempt = read();
            if (!attempt) return null;
            if (!isValid(attempt, accountId)) {
                write(null);
                return null;
            }
            return attempt;
        },
        /** Starts a new attempt (new key). Call only when there is no unfinished one. */
        start(accountId, cardToken) {
            const attempt = { key: newKey(), cardToken, accountId, startedAt: now() };
            write(attempt);
            return attempt;
        },
        /** The outcome is known: forget the attempt (a later purchase gets a new key). */
        clear() {
            write(null);
        },
    };
}

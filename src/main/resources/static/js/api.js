/**
 * Muse Café API client (Milestone 3, F1).
 *
 * The one place that talks to the backend. Pages use the shared instance exported by layout.js
 * (`api` for typed endpoints, `client` for raw calls) instead of calling fetch directly; tests build
 * their own with {@link createApiClient}. The client:
 *   - prefixes paths with the same-origin base "/api";
 *   - sends and parses JSON;
 *   - adds "Authorization: Bearer <token>" when a session token is stored;
 *   - unwraps the backend envelope: {"data": …} on success, {"error": {"status", "message"}} on failure;
 *   - turns every failure into an {@link ApiError} (status 0 = network failure or unreadable response);
 *   - on 401 for an authenticated request, clears the stored session and calls onUnauthorized.
 *
 * It touches no browser globals when imported, so Node's test runner can load it.
 */

export const API_BASE = "/api";

/** Error thrown by every API call that does not succeed. */
export class ApiError extends Error {
    /**
     * @param {number} status HTTP status, or 0 when no usable response arrived
     * @param {string} message human-readable message (the backend's own when it sent one)
     * @param {{cause?: unknown}} [options]
     */
    constructor(status, message, options = {}) {
        super(message, options.cause === undefined ? undefined : { cause: options.cause });
        this.name = "ApiError";
        this.status = status;
    }

    get isUnauthorized() { return this.status === 401; }
    get isForbidden() { return this.status === 403; }
    get isNotFound() { return this.status === 404; }
    get isConflict() { return this.status === 409; }
    get isValidation() { return this.status === 400 || this.status === 422; }
    get isNetwork() { return this.status === 0; }
    get isServer() { return this.status >= 500; }
}

const NETWORK_MESSAGE = "We couldn't reach Muse Café. Check your connection and try again.";

function fallbackMessage(status) {
    if (status === 401) return "Please sign in to continue.";
    if (status === 403) return "You don't have access to that.";
    if (status === 404) return "We couldn't find that.";
    if (status >= 500) return "Something went wrong on our side. Please try again.";
    return `Request failed (${status}).`;
}

/**
 * Builds an API client.
 *
 * @param {object} deps
 * @param {typeof fetch} deps.fetch fetch implementation
 * @param {{getToken(): string|null, clear(): void}} deps.tokenStore where the session token lives
 * @param {(error: ApiError) => void} [deps.onUnauthorized] called after a 401 on an authenticated request
 * @param {string} [deps.baseUrl] path prefix, default "/api"
 */
export function createApiClient({ fetch: fetchImpl, tokenStore, onUnauthorized = () => {}, baseUrl = API_BASE }) {
    if (typeof fetchImpl !== "function") {
        throw new TypeError("createApiClient needs a fetch function");
    }

    /**
     * @param {string} method
     * @param {string} path path below the base, e.g. "/menu" or "/orders/7"
     * @param {object} [options]
     * @param {unknown} [options.body] JSON-serialised when present
     * @param {Record<string,string>} [options.headers] extra headers (e.g. Idempotency-Key)
     * @param {boolean} [options.auth=true] send the stored token when there is one
     * @param {AbortSignal} [options.signal]
     * @returns {Promise<any>} the envelope's "data" (null for an empty body)
     */
    async function request(method, path, { body, headers = {}, auth = true, signal } = {}) {
        const finalHeaders = { Accept: "application/json", ...headers };
        if (body !== undefined) {
            finalHeaders["Content-Type"] = "application/json";
        }
        const token = auth ? tokenStore.getToken() : null;
        if (token) {
            finalHeaders.Authorization = `Bearer ${token}`;
        }

        let response;
        try {
            response = await fetchImpl(baseUrl + path, {
                method,
                headers: finalHeaders,
                body: body === undefined ? undefined : JSON.stringify(body),
                credentials: "same-origin",
                signal,
            });
        } catch (cause) {
            if (cause && cause.name === "AbortError") throw cause;
            throw new ApiError(0, NETWORK_MESSAGE, { cause });
        }

        const payload = await readJson(response);

        if (!response.ok) {
            const message = payload?.error?.message || fallbackMessage(response.status);
            const error = new ApiError(response.status, message);
            if (response.status === 401 && token) {
                tokenStore.clear();
                onUnauthorized(error);
            }
            throw error;
        }

        if (payload === undefined) {
            throw new ApiError(0, "Muse Café sent a response we couldn't read.");
        }
        return payload === null ? null : (payload.data ?? null);
    }

    return {
        request,
        get: (path, options) => request("GET", path, options),
        post: (path, body, options) => request("POST", path, { ...options, body }),
        put: (path, body, options) => request("PUT", path, { ...options, body }),
        delete: (path, options) => request("DELETE", path, options),
    };
}

/** Parses a JSON body: null for an empty body, undefined when the body is not JSON. */
async function readJson(response) {
    let text;
    try {
        text = await response.text();
    } catch {
        return undefined;
    }
    if (!text) return null;
    try {
        return JSON.parse(text);
    } catch {
        return undefined;
    }
}

/**
 * Typed endpoint helpers, one per backend route in docs/API-REFERENCE.md. Pages call these rather
 * than spelling out paths, so a route change is a one-line edit here.
 */
export function createEndpoints(client) {
    const id = (value) => encodeURIComponent(String(value));
    return {
        register: (details) => client.post("/accounts", details, { auth: false }),
        login: (email, password) => client.post("/auth/login", { email, password }, { auth: false }),
        logout: () => client.post("/auth/logout"),
        me: () => client.get("/me"),
        dashboard: () => client.get("/dashboard"),
        menu: () => client.get("/menu", { auth: false }),
        cart: () => client.get("/cart"),
        addToCart: (menuItemId, quantity = 1) => client.post("/cart/items", { menuItemId, quantity }),
        setCartQuantity: (menuItemId, quantity) => client.put(`/cart/items/${id(menuItemId)}`, { quantity }),
        removeFromCart: (menuItemId) => client.delete(`/cart/items/${id(menuItemId)}`),
        clearCart: () => client.delete("/cart"),
        checkout: (cardToken, idempotencyKey) =>
            client.post("/checkout", { cardToken }, { headers: { "Idempotency-Key": idempotencyKey } }),
        pay: (orderId, cardToken) => client.post(`/orders/${id(orderId)}/payment`, { cardToken }),
        order: (orderId) => client.get(`/orders/${id(orderId)}`),
        orders: () => client.get("/orders"),
    };
}

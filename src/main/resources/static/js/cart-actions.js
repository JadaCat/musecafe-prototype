/**
 * Muse Café add-to-cart action (Milestone 3, F3). No DOM access: dependencies are injected so it is unit-tested
 * in Node; pages/menu.js wires it to the buttons.
 *
 * POST /api/cart/items {menuItemId, quantity} returns the full cart view; errors (docs/API-REFERENCE.md):
 * 400 quantity, 401 not signed in, 403 not a customer, 404 unknown item, 409 unavailable or retired item.
 */
import { loginUrl } from "./redirect.js";

/**
 * @param {object} deps
 * @param {{addToCart(id: string, quantity: number): Promise<any>}} deps.api
 * @param {{isSignedIn(): boolean}} deps.session
 * @param {(url: string) => void} deps.navigate redirect (location.assign in the browser)
 * @param {(item: object) => string} deps.returnTo where to come back after signing in, for an item
 * @returns {{add(item: object): Promise<object>, isPending(id: string): boolean}}
 *
 * add() never throws. It resolves with one of:
 *   {status: "added", item, itemCount, subtotal}
 *   {status: "redirect", url}                      signed out (or session expired): sent to the login page
 *   {status: "unavailable", item, message}         known unavailable, or the server says so (404/409)
 *   {status: "busy", item}                         a request for this item is already running
 *   {status: "error", item, message}               anything else; the item is still available
 */
export function createAddToCart({ api, session, navigate, returnTo }) {
    const pending = new Set();

    async function add(item) {
        if (!item || !item.id) return { status: "error", item, message: "That item couldn't be found." };
        if (!item.orderable) {
            return { status: "unavailable", item, message: `${item.name} is currently unavailable.` };
        }
        if (!session.isSignedIn()) {
            const url = loginUrl(returnTo(item));
            navigate(url);
            return { status: "redirect", url };
        }
        if (pending.has(item.id)) return { status: "busy", item };

        pending.add(item.id);
        try {
            const cart = await api.addToCart(item.id, 1);
            return { status: "added", item, itemCount: cart?.itemCount ?? null, subtotal: cart?.subtotal ?? null };
        } catch (error) {
            return describeFailure(item, error, { navigate, returnTo });
        } finally {
            pending.delete(item.id);
        }
    }

    return { add, isPending: (id) => pending.has(id) };
}

function describeFailure(item, error, { navigate, returnTo }) {
    const status = typeof error?.status === "number" ? error.status : 0;
    if (status === 401) {
        const url = loginUrl(returnTo(item), { expired: 1 });
        navigate(url);
        return { status: "redirect", url };
    }
    if (status === 409) {
        return { status: "unavailable", item, message: `Sorry, ${item.name} has just become unavailable.` };
    }
    if (status === 404) {
        return { status: "unavailable", item, message: `Sorry, ${item.name} is no longer on the menu.` };
    }
    if (status === 403) {
        return { status: "error", item, message: "Only customer accounts can add items to a cart." };
    }
    if (status === 400) {
        return { status: "error", item, message: error.message || "That quantity isn't allowed." };
    }
    if (status === 0) {
        return { status: "error", item, message: "We couldn't reach Muse Café, so nothing was added. Check your connection and try again." };
    }
    return { status: "error", item, message: `Something went wrong, so ${item.name} wasn't added. Please try again.` };
}

/**
 * Muse Café cart editing (Milestone 3, F4): quantity changes, removal and clearing through the cart API. No DOM
 * access; the API is injected so it is unit-tested in Node.
 *
 * One request at a time for the whole cart: every response is the complete cart, so letting two run together
 * could let an older answer overwrite a newer one. While a request runs, further actions return "busy".
 *
 *   PUT    /api/cart/items/{id} {quantity 0–99}  0 removes; 404 not in the cart; 409 raising an unavailable line
 *   DELETE /api/cart/items/{id}                  404 not in the cart
 *   DELETE /api/cart                             empties the cart
 */
import { MAX_QUANTITY, cartModel, changeMessage, parseQuantity } from "./cart-model.js";

/**
 * @param {{api: {setCartQuantity: Function, removeFromCart: Function, clearCart: Function}}} deps
 * Each action resolves (never throws) with one of:
 *   {status: "updated" | "removed" | "cleared", cart, message}   cart = cartModel(server response)
 *   {status: "unchanged"}                                          nothing to send
 *   {status: "invalid", message}                                   rejected before sending
 *   {status: "busy"}                                               another request is running
 *   {status: "unauthorized"}                                       401: layout.js sends the visitor to log in
 *   {status: "refresh", message}                                   404/409: the cart changed elsewhere; reload it
 *   {status: "error", message}                                     anything else; nothing changed
 */
export function createCartEditor({ api }) {
    let busy = false;

    async function run(send, onSuccess, line) {
        if (busy) return { status: "busy" };
        busy = true;
        try {
            const cart = cartModel(await send());
            return onSuccess(cart);
        } catch (error) {
            return describeFailure(error, line);
        } finally {
            busy = false;
        }
    }

    function setQuantity(line, requested) {
        const parsed = parseQuantity(requested);
        if (!parsed.ok) return Promise.resolve({ status: "invalid", message: parsed.error });
        const quantity = parsed.value;
        if (quantity === line.quantity) return Promise.resolve({ status: "unchanged" });
        if (quantity > line.quantity && !line.orderable) {
            return Promise.resolve({
                status: "invalid",
                message: `${line.name} is no longer available, so its quantity can only be lowered or removed.`,
            });
        }
        return run(
            () => api.setCartQuantity(line.id, quantity),
            (cart) => ({ status: quantity === 0 ? "removed" : "updated", cart, message: changeMessage(quantity === 0 ? "removed" : "updated", line, cart) }),
            line,
        );
    }

    return {
        isBusy: () => busy,
        setQuantity,
        increase: (line) => (line.quantity >= MAX_QUANTITY
            ? Promise.resolve({ status: "invalid", message: `You can order at most ${MAX_QUANTITY} of an item.` })
            : setQuantity(line, line.quantity + 1)),
        decrease: (line) => setQuantity(line, Math.max(0, line.quantity - 1)),
        remove: (line) => run(() => api.removeFromCart(line.id), (cart) => ({ status: "removed", cart, message: changeMessage("removed", line, cart) }), line),
        clear: () => run(() => api.clearCart(), (cart) => ({ status: "cleared", cart, message: changeMessage("cleared", null, cart) }), null),
    };
}

function describeFailure(error, line) {
    const status = typeof error?.status === "number" ? error.status : 0;
    const name = line?.name ?? "That item";
    if (status === 401) return { status: "unauthorized" };
    if (status === 404) {
        return { status: "refresh", message: `${name} is no longer in your cart. Your cart has been refreshed.` };
    }
    if (status === 409) {
        return { status: "refresh", message: `${name} is no longer available, so its quantity can only be lowered or removed.` };
    }
    if (status === 403) return { status: "error", message: "Only customer accounts have a cart." };
    if (status === 400) return { status: "error", message: error.message || "That change isn't allowed." };
    if (status === 0) return { status: "error", message: "We couldn't reach Muse Café, so your cart wasn't changed. Check your connection and try again." };
    return { status: "error", message: "Something went wrong, so your cart wasn't changed. Please try again." };
}

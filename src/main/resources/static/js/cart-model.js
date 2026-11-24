/**
 * Muse Café cart model (Milestone 3, F4). Pure functions, unit-tested in Node; pages/cart.js renders them.
 *
 * Every cart endpoint returns the cart view (docs/API-REFERENCE.md, CartView):
 *   {cartId|null, items:[{menuItemId, name, categoryName, unitPrice, quantity, lineTotal, orderable}],
 *    itemCount, subtotal, allItemsOrderable}
 * itemCount is units across all lines; subtotal counts orderable lines only; an unavailable line keeps a
 * lineTotal at the current price but is left out of the subtotal. Money is a two-decimal string and is only
 * formatted here, never calculated: the server's numbers are the truth.
 */
import { formatMoney, pluralize } from "./format.js";

export const MIN_QUANTITY = 0; // 0 removes the line (PUT /api/cart/items/{id})
export const MAX_QUANTITY = 99; // CartItem.MAX_QUANTITY

/** Cart view → display model. */
export function cartModel(view) {
    const rawItems = Array.isArray(view?.items) ? view.items : [];
    const lines = rawItems
        .filter((raw) => raw && typeof raw.menuItemId === "string" && raw.menuItemId)
        .map((raw) => {
            const quantity = Number.isInteger(raw.quantity) ? raw.quantity : 0;
            const orderable = raw.orderable === true;
            return {
                id: raw.menuItemId,
                name: typeof raw.name === "string" && raw.name.trim() ? raw.name.trim() : "Menu item",
                category: typeof raw.categoryName === "string" ? raw.categoryName : "",
                unitPrice: formatMoney(raw.unitPrice),
                quantity,
                lineTotal: formatMoney(raw.lineTotal),
                orderable,
                canIncrease: orderable && quantity < MAX_QUANTITY,
                canDecrease: quantity > MIN_QUANTITY,
            };
        });
    const itemCount = Number.isInteger(view?.itemCount) && view.itemCount > 0 ? view.itemCount : 0;
    const unavailable = lines.filter((line) => !line.orderable);
    const model = {
        cartId: view?.cartId ?? null,
        lines,
        itemCount,
        itemLabel: pluralize(itemCount, "item"),
        subtotal: formatMoney(view?.subtotal ?? "0.00"),
        isEmpty: lines.length === 0,
        unavailable,
        hasUnavailable: unavailable.length > 0 || (lines.length > 0 && view?.allItemsOrderable === false),
    };
    model.checkout = checkoutEligibility(model);
    return model;
}

/**
 * Whether the customer may go to checkout, and why not. The server refuses checkout of an empty cart and of a
 * cart with unavailable lines (409); the page explains that before the customer gets there.
 */
export function checkoutEligibility(model) {
    if (!model || model.isEmpty) {
        return { allowed: false, reason: "Your cart is empty. Add something from the menu to check out." };
    }
    if (model.hasUnavailable) {
        const names = model.unavailable.map((line) => line.name);
        const list = names.length ? `: ${names.join(", ")}` : "";
        return {
            allowed: false,
            reason: `Some items are no longer available${list}. Remove ${names.length === 1 ? "it" : "them"} to check out.`,
        };
    }
    return { allowed: true, reason: null };
}

/**
 * Parses a typed quantity. Whole numbers 0–99 only (0 removes the item).
 * @returns {{ok: true, value: number} | {ok: false, error: string}}
 */
export function parseQuantity(input) {
    const text = typeof input === "number" ? String(input) : typeof input === "string" ? input.trim() : "";
    if (text === "") return { ok: false, error: `Enter a quantity from ${MIN_QUANTITY} to ${MAX_QUANTITY}.` };
    if (!/^\d+$/.test(text)) return { ok: false, error: `Enter a whole number from ${MIN_QUANTITY} to ${MAX_QUANTITY}.` };
    const value = Number(text);
    if (value > MAX_QUANTITY) return { ok: false, error: `You can order at most ${MAX_QUANTITY} of an item.` };
    return { ok: true, value };
}

/** Feedback for a confirmed change, worded from the server's new cart. */
export function changeMessage(action, line, after) {
    const remaining = after ? ` Your cart now has ${pluralize(after.itemCount, "item")}.` : "";
    if (action === "cleared") return "Your cart has been cleared.";
    if (action === "removed") return `${line.name} was removed from your cart.${remaining}`;
    const updated = after?.lines.find((l) => l.id === line.id);
    if (!updated) return `${line.name} was removed from your cart.${remaining}`;
    return `${line.name} quantity updated to ${updated.quantity}.${remaining}`;
}

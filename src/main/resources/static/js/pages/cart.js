/**
 * Shopping cart page (Milestone 3, F4). The server's cart view is the only state: the page renders it, sends a
 * change, and re-renders from the response, so nothing changes on screen until the server confirms it. Nothing is
 * kept in localStorage. Shaping and rules live in ../cart-model.js and ../cart-editor.js (unit-tested).
 */
import { initLayout, api } from "../layout.js";
import { cartModel, MAX_QUANTITY, MIN_QUANTITY } from "../cart-model.js";
import { createCartEditor } from "../cart-editor.js";
import { h, replace } from "../ui/dom.js";
import { button, emptyState, errorState, notice } from "../ui/components.js";

const els = {
    cart: document.getElementById("cart"),
    status: document.getElementById("cart-status"),
    title: document.getElementById("cart-title"),
    dialog: document.getElementById("clear-dialog"),
};
const editor = createCartEditor({ api });
let model = null;
// True from the start of a change until its result has been rendered. A re-render removes the focused quantity
// field, and the browser then fires that field's "change" event synchronously, mid-render; without this guard that
// event started a second, overlapping busy cycle that re-enabled the new controls (DEF-T2-01).
let acting = false;

if (initLayout()) {
    load();
}

/* ---------- Loading ---------- */

async function load({ keepStatus = false } = {}) {
    if (!keepStatus) els.status.replaceChildren();
    replace(els.cart, loadingView());
    els.cart.setAttribute("aria-busy", "true");
    try {
        model = cartModel(await api.cart());
        render();
    } catch (error) {
        if (error?.isUnauthorized) return; // layout.js is redirecting to the login page
        replace(els.cart, failureView(error));
    } finally {
        els.cart.removeAttribute("aria-busy");
    }
}

function loadingView() {
    return h(
        "div",
        null,
        h("p.loading", { role: "status" }, h("span.spinner", { "aria-hidden": "true" }), h("span", { text: "Loading your cart…" })),
        h("div.cart__layout", { "aria-hidden": "true" }, h("div.skeleton.skeleton--card"), h("div.skeleton.skeleton--card")),
    );
}

function failureView(error) {
    if (error?.isForbidden) {
        return errorState({ title: "The cart is for customer accounts", message: "You're signed in with a staff account." });
    }
    return errorState({
        title: error?.isNetwork ? "We couldn't reach Muse Café" : "We couldn't load your cart",
        message: error?.isNetwork ? "Check your internet connection, then try again." : "Something went wrong on our side. Please try again in a moment.",
        onRetry: () => load(),
    });
}

/* ---------- Rendering ---------- */

function render(focusKey = null) {
    if (model.isEmpty) {
        replace(
            els.cart,
            h(
                "div.cart__layout",
                null,
                emptyState({
                    title: "Your cart is empty",
                    message: "Browse the menu and add something you'd like. It will appear here.",
                    iconName: "bag",
                    action: button("Browse the menu", { href: "/menu.html" }),
                }),
                summary(),
            ),
        );
    } else {
        replace(els.cart, h("div.cart__layout", null, linesView(), summary()));
    }
    restoreFocus(focusKey);
}

function linesView() {
    return h(
        "section.cart__lines",
        { "aria-labelledby": "cart-lines-heading" },
        h(
            "div.section-heading",
            null,
            h("h2.mb-0", { id: "cart-lines-heading", text: "Items" }),
            h("button.btn.btn--ghost.btn--sm", { type: "button", "data-focus-key": "clear", onClick: confirmClear, text: "Clear cart" }),
        ),
        model.hasUnavailable &&
            notice("Items marked unavailable can't be checked out. Remove them to continue to checkout.", { tone: "warning", title: "Some items are no longer available" }),
        h("ul.cart-list", { role: "list" }, model.lines.map((line) => h("li", null, lineView(line)))),
    );
}

function lineView(line) {
    const nameId = `line-${line.id}-name`;
    const noteId = `line-${line.id}-note`;
    const errorId = `line-${line.id}-error`;
    const input = h("input.input.quantity__input", {
        type: "text",
        inputmode: "numeric",
        pattern: "[0-9]*",
        autocomplete: "off",
        value: String(line.quantity),
        id: `line-${line.id}-qty`,
        "aria-label": `Quantity of ${line.name}`,
        "aria-describedby": `line-${line.id}-qty-hint`,
        "data-focus-key": `qty-${line.id}`,
        // No maxlength: it would silently turn a typed "100" into "10". Validation explains the 0–99 limit instead.
    });
    input.addEventListener("keydown", (event) => {
        if (event.key === "Enter") {
            event.preventDefault();
            commitTyped(line, input);
        } else if (event.key === "Escape") {
            input.value = String(line.quantity);
            clearLineError(line);
        }
    });
    input.addEventListener("change", () => commitTyped(line, input));

    const decrease = h(
        "button.icon-btn",
        {
            type: "button",
            "aria-label": line.quantity === 1 ? `Remove ${line.name} (quantity 1)` : `Decrease quantity of ${line.name}`,
            "data-focus-key": `dec-${line.id}`,
            disabled: !line.canDecrease,
            onClick: (event) => act(event.currentTarget, () => editor.decrease(line), line),
        },
        "−",
    );
    const increase = h(
        "button.icon-btn",
        {
            type: "button",
            "aria-label": `Increase quantity of ${line.name}`,
            "data-focus-key": `inc-${line.id}`,
            disabled: !line.canIncrease,
            onClick: (event) => act(event.currentTarget, () => editor.increase(line), line),
        },
        "+",
    );
    const remove = h("button.btn.btn--ghost.btn--sm.cart-line__remove", {
        type: "button",
        "aria-label": `Remove ${line.name} from your cart`,
        "data-focus-key": `remove-${line.id}`,
        onClick: (event) => act(event.currentTarget, () => editor.remove(line), line),
        text: "Remove",
    });

    return h(
        "article.cart-line",
        { id: `line-${line.id}`, "data-line-id": line.id, "data-available": String(line.orderable), class: line.orderable ? null : "cart-line--unavailable", "aria-labelledby": nameId },
        h(
            "div.cart-line__info",
            null,
            h("h3.cart-line__name", { id: nameId, text: line.name }),
            h(
                "p.cart-line__meta",
                null,
                h("span.cart-line__unit", { "data-field": "unit-price", text: `${line.unitPrice} each` }),
                line.orderable
                    ? h("span.status.status--success", { text: "Available" })
                    : h("span.status.status--danger", { text: "Unavailable" }),
            ),
            !line.orderable && h("p.cart-line__note", { id: noteId, text: "No longer available, so it can't be checked out. Remove it to continue." }),
        ),
        h(
            "div.cart-line__controls",
            null,
            h(
                "div.quantity",
                { role: "group", "aria-label": `Quantity of ${line.name}` },
                decrease,
                input,
                increase,
            ),
            h("p.visually-hidden", { id: `line-${line.id}-qty-hint`, text: `Type a number from ${MIN_QUANTITY} to ${MAX_QUANTITY} and press Enter. 0 removes the item.${line.orderable ? "" : " This item can only be lowered or removed."}` }),
            remove,
        ),
        h("div.cart-line__total", null, h("span.visually-hidden", { text: "Line total: " }), h("span.price", { "data-field": "line-total", text: line.lineTotal })),
        h("p.field__error.cart-line__error", { id: errorId, hidden: true, role: "alert" }),
    );
}

function summary() {
    const { allowed, reason } = model.checkout;
    const checkout = allowed
        ? h("a.btn.btn--accent.btn--block", { href: "/checkout.html", "data-focus-key": "checkout", id: "checkout-button", text: "Go to checkout" })
        : h("button.btn.btn--accent.btn--block", { type: "button", disabled: true, id: "checkout-button", "aria-describedby": "checkout-reason", text: "Go to checkout" });
    return h(
        "aside.card.cart-summary",
        { "aria-labelledby": "summary-heading" },
        h(
            "div.card__body",
            null,
            h("h2.card__title", { id: "summary-heading", text: "Summary" }),
            h(
                "dl.cart-summary__rows",
                null,
                h("div", null, h("dt", { text: "Items" }), h("dd", { "data-field": "item-count", text: model.itemLabel })),
                h("div.cart-summary__subtotal", null, h("dt", { text: "Subtotal" }), h("dd.price", { "data-field": "subtotal", text: model.subtotal })),
            ),
            model.hasUnavailable && h("p.cart-summary__fine", { text: "Unavailable items are not included in the subtotal." }),
            h("p.cart-summary__fine", { text: "Calculated by Muse Café at current menu prices. There are no extra fees." }),
            checkout,
            !allowed && h("p.cart-summary__reason", { id: "checkout-reason", text: reason }),
            h("a.cart-summary__continue", { href: "/menu.html", text: "Continue shopping" }),
        ),
    );
}

/* ---------- Changes ---------- */

function commitTyped(line, input) {
    // A re-render replaces the inputs; the old one can still fire "change" (even before it is detached). Only act on
    // the input that is on the page, when no other change is in progress, against the line as the server last
    // described it.
    if (acting || editor.isBusy() || !input.isConnected) return;
    const current = model?.lines.find((l) => l.id === line.id);
    if (!current) return;
    const value = input.value;
    act(input, () => editor.setQuantity(current, value), current, { typed: true });
}

async function act(control, action, line, { typed = false } = {}) {
    if (acting || editor.isBusy()) return; // one change at a time, including its re-render; repeats are ignored
    acting = true;
    try {
        await applyChange(control, action, line, typed);
    } finally {
        acting = false;
    }
}

async function applyChange(control, action, line, typed) {
    // Remember where the customer was before controls are disabled (disabling can drop focus).
    const focusKey = control?.dataset?.focusKey ?? document.activeElement?.dataset?.focusKey ?? null;
    clearLineError(line);
    setBusy(true, control);
    let result;
    try {
        result = await action();
    } finally {
        setBusy(false, control);
    }
    switch (result.status) {
        case "updated":
        case "removed":
        case "cleared":
            model = result.cart;
            render(focusKey);
            showStatus(result.message, "success");
            break;
        case "invalid":
            showLineError(line, result.message);
            if (typed) {
                const input = document.getElementById(`line-${line.id}-qty`);
                input?.setAttribute("aria-invalid", "true");
                input?.focus();
            }
            break;
        case "refresh":
            showStatus(result.message, "warning");
            await load({ keepStatus: true });
            restoreFocus(focusKey);
            break;
        case "error":
            if (typed) {
                const input = document.getElementById(`line-${line?.id}-qty`);
                if (input) input.value = String(line.quantity);
            }
            showStatus(result.message, "error");
            break;
        default:
            // "unchanged": put the typed text back to the confirmed value; "busy"/"unauthorized": nothing to do.
            if (typed && line) {
                const input = document.getElementById(`line-${line.id}-qty`);
                if (input) input.value = String(line.quantity);
            }
    }
}

function setBusy(on, control) {
    els.cart.toggleAttribute("aria-busy", on);
    for (const el of els.cart.querySelectorAll("button, input")) {
        if (el.id === "checkout-button") continue;
        if (on) {
            el.dataset.wasDisabled = String(el.disabled);
            if (el.tagName === "INPUT") el.readOnly = true;
            else el.disabled = true;
        } else {
            // Only restore controls this busy cycle disabled. Controls rendered after it began (from the server's new
            // cart) already have the right state and must not be touched.
            if (!("wasDisabled" in el.dataset)) continue;
            if (el.tagName === "INPUT") el.readOnly = false;
            else el.disabled = el.dataset.wasDisabled === "true";
            delete el.dataset.wasDisabled;
        }
    }
    if (control && control.tagName === "BUTTON") control.toggleAttribute("aria-busy", on);
}

async function confirmClear() {
    if (editor.isBusy() || !model || model.isEmpty) return;
    els.dialog.querySelector("#clear-dialog-message").textContent =
        `This removes all ${model.itemLabel} from your cart. You can't undo this.`;
    els.dialog.returnValue = "";
    els.dialog.showModal();
    const choice = await new Promise((resolve) => els.dialog.addEventListener("close", () => resolve(els.dialog.returnValue), { once: true }));
    if (choice !== "clear") {
        document.querySelector('[data-focus-key="clear"]')?.focus();
        return;
    }
    await act(document.querySelector('[data-focus-key="clear"]'), () => editor.clear(), null);
}

/* ---------- Feedback and focus ---------- */

function showStatus(message, tone) {
    const content = notice(message, { tone, title: tone === "success" ? "Cart updated" : tone === "warning" ? "Cart refreshed" : "Cart not changed" });
    content.removeAttribute("role"); // the container is the live region
    replace(els.status, content);
}

function showLineError(line, message) {
    const error = line && document.getElementById(`line-${line.id}-error`);
    if (error) {
        error.textContent = message;
        error.hidden = false;
    } else {
        showStatus(message, "error");
    }
}

function clearLineError(line) {
    if (!line) return;
    const error = document.getElementById(`line-${line.id}-error`);
    if (error) {
        error.textContent = "";
        error.hidden = true;
    }
    document.getElementById(`line-${line.id}-qty`)?.removeAttribute("aria-invalid");
}

function restoreFocus(key) {
    if (!key) return;
    const target = els.cart.querySelector(`[data-focus-key="${CSS.escape(key)}"]`);
    if (target && !target.disabled) {
        target.focus();
        return;
    }
    // The control is gone (line removed) or disabled (limit reached): keep focus nearby.
    const lineId = key.replace(/^(qty|dec|inc|remove)-/, "");
    const sameLine = els.cart.querySelector(`#line-${CSS.escape(lineId)} input`);
    (sameLine ?? els.title).focus();
}

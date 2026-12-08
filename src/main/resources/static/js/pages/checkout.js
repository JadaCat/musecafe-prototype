/**
 * Checkout page (Milestone 3, F5). Shows the server's cart, checks it can be ordered, takes a demonstration payment
 * choice and places the order with an idempotency key. Every outcome continues on order.html?id=…, which reads the
 * order from the server. Flow rules live in ../checkout.js and ../checkout-attempt.js (unit-tested).
 */
import { initLayout, api } from "../layout.js";
import { session } from "../session.js";
import { cartModel } from "../cart-model.js";
import { createAttemptStore } from "../checkout-attempt.js";
import { createCheckout, paymentOption } from "../checkout.js";
import { h, replace } from "../ui/dom.js";
import { button, emptyState, errorState, notice, withBusy } from "../ui/components.js";
import { paymentSelector } from "../ui/payment.js";
import { itemsTable } from "../ui/items-table.js";

const els = {
    root: document.getElementById("checkout"),
    status: document.getElementById("checkout-status"),
    title: document.getElementById("checkout-title"),
};

if (initLayout()) {
    const attempts = createAttemptStore(safeSessionStorage());
    const checkout = createCheckout({ api, attempts, accountId: session.get()?.accountId ?? null });
    load(checkout);
}

function safeSessionStorage() {
    try {
        return globalThis.sessionStorage ?? null;
    } catch {
        return null;
    }
}

/* ---------- Loading ---------- */

async function load(checkout) {
    replace(els.root, h("p.loading", { role: "status" }, h("span.spinner", { "aria-hidden": "true" }), h("span", { text: "Loading your order…" })));
    els.root.setAttribute("aria-busy", "true");
    let model;
    try {
        model = cartModel(await api.cart());
    } catch (error) {
        els.root.removeAttribute("aria-busy");
        if (error?.isUnauthorized) return; // layout.js redirects to the login page
        if (error?.isForbidden) {
            replace(els.root, errorState({ title: "Checkout is for customer accounts", message: "You're signed in with a staff account, which can't place orders." }));
            return;
        }
        replace(
            els.root,
            errorState({
                title: error?.isNetwork ? "We couldn't reach Muse Café" : "We couldn't load your order",
                message: error?.isNetwork ? "Check your internet connection, then try again." : "Something went wrong on our side. Please try again in a moment.",
                onRetry: () => load(checkout),
            }),
        );
        return;
    }
    els.root.removeAttribute("aria-busy");

    const unfinished = checkout.pending();
    if (unfinished) {
        // An earlier attempt never got a definite answer (refresh, lost connection, expired session). Resending it is
        // safe: it returns the order if one was placed, or places it once.
        replace(els.root, recoveryView(checkout, model, unfinished));
        return;
    }
    if (!model.checkout.allowed) {
        replace(els.root, blockedView(model));
        return;
    }
    replace(els.root, checkoutView(checkout, model));
}

/* ---------- Views ---------- */

function blockedView(model) {
    return h(
        "div.checkout__layout",
        null,
        emptyState({
            title: model.isEmpty ? "There's nothing to check out" : "Some items can't be ordered",
            message: model.checkout.reason,
            iconName: model.isEmpty ? "bag" : "alert",
            action: h(
                "div.cluster",
                null,
                button("Back to your cart", { href: "/cart.html" }),
                model.isEmpty && button("Browse the menu", { variant: "secondary", href: "/menu.html" }),
            ),
        }),
    );
}

function orderSummary(model, { heading = "Your order" } = {}) {
    return h(
        "section.card.checkout-summary",
        { "aria-labelledby": "summary-heading" },
        h(
            "div.card__body",
            null,
            h("div.section-heading", null, h("h2.card__title.mb-0", { id: "summary-heading", text: heading }), h("a", { href: "/cart.html", text: "Edit cart" })),
            itemsTable(model.lines.map((l) => ({ name: l.name, quantity: l.quantity, unitPrice: l.unitPrice, lineTotal: l.lineTotal })), "Items in your order"),
            h(
                "dl.totals",
                null,
                h("div", null, h("dt", { text: "Subtotal" }), h("dd", { "data-field": "subtotal", text: model.subtotal })),
                h("div", null, h("dt", { text: "Taxes and fees" }), h("dd", { text: "None" })),
                h("div.totals__grand", null, h("dt", { text: "Total" }), h("dd.price", { "data-field": "total", text: model.subtotal })),
            ),
            h("p.totals__note", { text: "Prices and totals are calculated by Muse Café. The final amount is confirmed on your order." }),
        ),
    );
}

function checkoutView(checkout, model) {
    const selector = paymentSelector({ name: "payment" });
    const submit = h("button.btn.btn--accent.btn--block", { type: "submit", id: "place-order", text: "Place order" });
    const form = h(
        "form.card.checkout-payment",
        { novalidate: true, "aria-labelledby": "payment-heading" },
        h(
            "div.card__body",
            null,
            h("h2.card__title", { id: "payment-heading", text: "Payment" }),
            selector.element,
            submit,
            h("a.checkout__back", { href: "/cart.html", text: "Back to cart" }),
        ),
    );
    form.addEventListener("submit", (event) => {
        event.preventDefault();
        place(checkout, submit, selector.value());
    });
    return h("div.checkout__layout", null, orderSummary(model), form);
}

function recoveryView(checkout, model, attempt) {
    const option = paymentOption(attempt.cardToken);
    const finish = h("button.btn.btn--accent.btn--block", { type: "button", id: "finish-checkout", text: "Finish my checkout" });
    finish.addEventListener("click", () => place(checkout, finish, attempt.cardToken));
    const panel = h(
        "section.card.checkout-payment.checkout-recovery",
        { "aria-labelledby": "recovery-heading" },
        h(
            "div.card__body",
            null,
            h("h2.card__title", { id: "recovery-heading", text: "Your last checkout didn't finish" }),
            notice(
                "We never got a definite answer for your last checkout, for example because the page was refreshed or the connection dropped. To make sure you're never charged twice, finish that same checkout here: if the order was already placed you'll see it, otherwise it is placed now, once.",
                { tone: "info", title: "Nothing will be charged twice" },
            ),
            h("p.checkout-recovery__token", null, "Demonstration payment: ", h("strong", { text: option ? option.label : attempt.cardToken }), " (", h("code", { text: attempt.cardToken }), ")"),
            finish,
            h("a.checkout__back", { href: "/cart.html", text: "Back to cart" }),
        ),
    );
    const summary = model.isEmpty
        ? h(
            "section.card.checkout-summary",
            null,
            h("div.card__body", null, h("h2.card__title", { text: "Your cart is empty now" }), h("p.text-muted.mb-0", { text: "That usually means the earlier checkout placed your order. Finish it to see the order." })),
        )
        : orderSummary(model, { heading: "Items in your cart" });
    return h("div.checkout__layout", null, summary, panel);
}

/* ---------- Placing the order ---------- */

async function place(checkout, control, token) {
    if (checkout.isBusy()) return; // repeated clicks while the request runs do nothing
    const label = control.textContent;
    control.textContent = "Placing your order…";
    els.root.setAttribute("aria-busy", "true");
    showStatus(null);
    let result;
    try {
        result = await withBusy(control, () => checkout.submit(token));
    } finally {
        els.root.removeAttribute("aria-busy");
    }
    if (result.status === "busy") return;
    control.textContent = label;

    switch (result.status) {
        case "placed":
            control.disabled = true;
            control.textContent = "Opening your order…";
            showStatus(notice(outcomeAnnouncement(result.outcome, result.order), { tone: result.outcome === "paid" ? "success" : "info" }));
            location.assign(`/order.html?id=${encodeURIComponent(result.order.orderId)}&placed=1`);
            break;
        case "unconfirmed":
            // The attempt is kept, so reloading shows the recovery panel next to the real cart.
            showStatus(notice(result.message, { tone: "warning", title: "We couldn't confirm your order" }));
            await load(checkout);
            els.title.focus();
            break;
        case "rejected":
            showStatus(notice(result.message, { tone: "warning", title: "Your order wasn't placed" }));
            await load(checkout);
            break;
        case "error":
            showStatus(notice(result.message, { tone: "error", title: "Your order wasn't placed" }));
            break;
        default:
            // "unauthorized": layout.js is sending the customer to sign in; the attempt is kept for afterwards.
            break;
    }
}

function outcomeAnnouncement(outcome, order) {
    if (outcome === "paid") return `Order ${order.orderNumber} is confirmed. Opening your confirmation…`;
    if (outcome === "declined") return `Order ${order.orderNumber} was placed but the payment was declined. Opening your order…`;
    if (outcome === "pending") return `Order ${order.orderNumber} was placed; the payment is waiting for confirmation. Opening your order…`;
    return `Order ${order.orderNumber} was placed. Opening your order…`;
}

function showStatus(content) {
    if (!content) {
        els.status.replaceChildren();
        return;
    }
    content.removeAttribute("role"); // the container is the live region
    replace(els.status, content);
}

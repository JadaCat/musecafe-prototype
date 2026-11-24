/**
 * Order confirmation page (Milestone 3, F5): /order.html?id=<orderId>. Reads the order from the server
 * (GET /api/orders/{id}, which answers 404 for another customer's order too) and shows it by outcome: confirmed,
 * declined (explicit retry through POST /api/orders/{id}/payment, never a new order), pending (no retry, a safe
 * status check) or unpaid. Shaping lives in ../order-model.js and the retry rules in ../checkout.js.
 */
import { initLayout, api } from "../layout.js";
import { orderModel } from "../order-model.js";
import { createPaymentRetry } from "../checkout.js";
import { h, replace } from "../ui/dom.js";
import { button, errorState, notice, orderStatusBadge, paymentStatusBadge, withBusy } from "../ui/components.js";
import { paymentSelector } from "../ui/payment.js";
import { itemsTable } from "../ui/items-table.js";

const params = new URLSearchParams(location.search);
const orderId = params.get("id");
const justPlaced = params.get("placed") === "1";
const els = {
    root: document.getElementById("order"),
    status: document.getElementById("order-status"),
    title: document.getElementById("order-title"),
    eyebrow: document.getElementById("order-eyebrow"),
};
const retries = createPaymentRetry({ api });

// Order ids are UUIDs; anything else can't be an order, so it is "not found" without asking the server.
const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

if (initLayout()) {
    if (!orderId || !UUID_PATTERN.test(orderId)) {
        els.title.textContent = "Order not found";
        replace(els.root, notFound("This link doesn't point to an order."));
    } else {
        load({ announce: justPlaced });
    }
}

/* ---------- Loading ---------- */

async function load({ announce = false, statusNote = null } = {}) {
    replace(els.root, h("p.loading", { role: "status" }, h("span.spinner", { "aria-hidden": "true" }), h("span", { text: "Loading your order…" })));
    els.root.setAttribute("aria-busy", "true");
    try {
        const model = orderModel(await api.order(orderId));
        render(model);
        if (statusNote) showStatus(statusNote);
        else if (announce) announce_(model);
        if (announce || statusNote) els.title.focus();
        return model;
    } catch (error) {
        if (error?.isUnauthorized) return null; // layout.js redirects to the login page, then back here
        // 404: no such order for this customer (another customer's order looks the same). 400: not a valid order id.
        const notFoundError = error?.isNotFound || error?.status === 400;
        els.title.textContent = notFoundError ? "Order not found" : "Your order";
        if (error?.isForbidden) {
            els.title.textContent = "Orders are for customer accounts";
            replace(els.root, errorState({ title: "This page is for customer accounts", message: "You're signed in with a staff account, which has no customer orders." }));
            return null;
        }
        replace(
            els.root,
            notFoundError
                ? notFound("We couldn't find this order in your account.")
                : errorState({
                    title: error?.isNetwork ? "We couldn't reach Muse Café" : "We couldn't load your order",
                    message: error?.isNetwork ? "Check your internet connection, then try again." : "Something went wrong on our side. Please try again in a moment.",
                    onRetry: () => load(),
                }),
        );
        return null;
    } finally {
        els.root.removeAttribute("aria-busy");
    }
}

function notFound(message) {
    const state = errorState({ title: "Order not found", message: `${message} Orders can only be viewed by the customer who placed them.` });
    state.append(h("div.state__actions", null, button("Go to your dashboard", { variant: "secondary", href: "/dashboard.html" })));
    return state;
}

/* ---------- Rendering ---------- */

function render(model) {
    els.title.textContent = model.heading;
    els.eyebrow.textContent = `Order ${model.number}`;
    document.title = `${model.title} — Muse Café`;
    replace(
        els.root,
        h(
            "div.order__layout",
            null,
            h(
                "div.order__main",
                null,
                h("div.order__outcome", { "data-outcome": model.outcome }, notice(model.message, { tone: model.tone, title: model.title })),
                model.canRetry && retryForm(model),
                (model.outcome === "pending" || model.outcome === "waiting" || model.outcome === "unknown") && statusCheck(),
                itemsCard(model),
            ),
            detailsCard(model),
        ),
    );
    // The outcome notice is shown in the page; announcements go through the live region only.
    els.root.querySelector(".order__outcome .notice")?.removeAttribute("role");
}

function itemsCard(model) {
    return h(
        "section.card",
        { "aria-labelledby": "items-heading" },
        h(
            "div.card__body",
            null,
            h("h2.card__title", { id: "items-heading", text: "Items" }),
            itemsTable(model.items, `Items in order ${model.number}`),
            h(
                "dl.totals",
                null,
                h("div", null, h("dt", { text: "Subtotal" }), h("dd", { "data-field": "subtotal", text: model.subtotal })),
                h("div.totals__grand", null, h("dt", { text: "Total" }), h("dd.price", { "data-field": "total", text: model.total })),
            ),
            h("p.totals__note", { text: "Prices as they were when the order was placed." }),
        ),
    );
}

function detailsCard(model) {
    const rows = [
        ["Order number", h("span.mono", { "data-field": "order-number", text: model.number })],
        ["Status", orderStatusBadge(model.status)],
        ["Placed", model.placedAt],
        model.paidAt && ["Paid", model.paidAt],
        model.paymentStatusCode && ["Payment", paymentStatusBadge(model.paymentStatusCode)],
        model.paymentReason && ["Payment note", model.paymentReason],
        ["Receipt", model.receiptNumber ? h("span.mono", { "data-field": "receipt", text: model.receiptNumber }) : h("span.text-muted", { "data-field": "receipt", text: "Issued once the order is paid" })],
    ].filter(Boolean);
    return h(
        "aside.card.order-details",
        { "aria-labelledby": "details-heading" },
        h(
            "div.card__body",
            null,
            h("h2.card__title", { id: "details-heading", text: "Order details" }),
            h("dl.meta-list", null, rows.map(([term, value]) => h("div", null, h("dt", { text: term }), h("dd", null, value)))),
            h("div.order-details__links", null, button("Back to the menu", { variant: "secondary", size: "sm", href: "/menu.html" }), h("a", { href: "/dashboard.html", text: "Go to your dashboard" })),
        ),
    );
}

function retryForm(model) {
    const selector = paymentSelector({ name: "retry-payment", legend: "Try the payment again" });
    const submit = h("button.btn.btn--accent", { type: "submit", id: "retry-payment", text: model.outcome === "declined" ? "Try payment again" : "Pay for this order" });
    const form = h("form.card.order-retry", { novalidate: true, "aria-labelledby": "retry-heading" }, h("div.card__body", null, h("h2.card__title", { id: "retry-heading", text: "Payment" }), selector.element, submit));
    form.addEventListener("submit", async (event) => {
        event.preventDefault();
        if (retries.isBusy()) return; // repeated clicks while the payment runs do nothing
        submit.textContent = "Processing payment…";
        const result = await withBusy(submit, () => retries.retry(model.id, selector.value()));
        if (result.status === "busy") return;
        submit.textContent = model.outcome === "declined" ? "Try payment again" : "Pay for this order";
        if (result.status === "done") {
            const updated = orderModel(result.order);
            render(updated);
            announce_(updated);
            els.title.focus();
        } else if (result.status === "reload" || result.status === "unconfirmed") {
            // Never assume what happened: show the order as the server has it now.
            await load({ statusNote: notice(result.message, { tone: "info", title: "Order refreshed" }) });
        } else if (result.status === "error") {
            showStatus(notice(result.message, { tone: "error", title: "Payment not started" }));
        }
    });
    return form;
}

function statusCheck() {
    const check = h("button.btn.btn--secondary", { type: "button", id: "check-status", text: "Check status again" });
    check.addEventListener("click", () => withBusy(check, () => load({ statusNote: notice("This is the latest status from Muse Café.", { tone: "info", title: "Status checked" }) })));
    return h("div.order__check", null, check, h("p.text-muted.mb-0", { text: "Checking only reads the order. It never starts another payment." }));
}

/** Screen-reader announcement of the outcome; the same message is already visible as the page's notice. */
function announce_(model) {
    replace(els.status, h("p.visually-hidden", { text: `${model.title}. ${model.message}` }));
}

function showStatus(content) {
    content.removeAttribute("role"); // the container is the live region
    replace(els.status, content);
}

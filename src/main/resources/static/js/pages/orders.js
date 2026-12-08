/**
 * Order history page (Milestone 3, F6): GET /api/orders, newest first, each order linking to the existing
 * /order.html?id=… page, which stays the single place for items, receipts, payment retries and pending
 * explanations. Shaping lives in ../orders-model.js (unit-tested). Nothing is stored in the browser.
 */
import { initLayout, api } from "../layout.js";
import { ordersModel } from "../orders-model.js";
import { h, replace } from "../ui/dom.js";
import { button, emptyState, errorState, orderStatusBadge, paymentStatusBadge } from "../ui/components.js";

const els = {
    root: document.getElementById("orders"),
    status: document.getElementById("orders-status"),
};

if (initLayout()) {
    load();
}

async function load() {
    announce("Loading your orders…");
    replace(els.root, loadingView());
    els.root.setAttribute("aria-busy", "true");
    try {
        const model = ordersModel(await api.orders());
        replace(els.root, model.isEmpty ? emptyView() : historyView(model));
        announce(model.isEmpty ? "You haven't placed any orders yet." : `Showing ${model.countLabel}, newest first.`);
    } catch (error) {
        if (error?.isUnauthorized) return; // layout.js sends the customer to log in, then back here
        replace(els.root, failureView(error));
        announce(error?.isForbidden ? "Order history is for customer accounts." : "Your orders couldn't be loaded.");
    } finally {
        els.root.removeAttribute("aria-busy");
    }
}

function announce(text) {
    els.status.textContent = text;
}

/* ---------- Views ---------- */

function loadingView() {
    return h(
        "div",
        { "aria-hidden": "true" },
        h("p.loading", null, h("span.spinner"), h("span", { text: "Loading your orders…" })),
        h("div.skeleton.skeleton--card"),
        h("div.skeleton.skeleton--card.mt-5"),
    );
}

function failureView(error) {
    if (error?.isForbidden) {
        return errorState({
            title: "Order history is for customer accounts",
            message: "You're signed in with a staff account, which has no customer orders. Staff tools arrive in a later milestone.",
        });
    }
    return errorState({
        title: error?.isNetwork ? "We couldn't reach Muse Café" : "We couldn't load your orders",
        message: error?.isNetwork ? "Check your internet connection, then try again." : "Something went wrong on our side. Please try again in a moment.",
        onRetry: load,
    });
}

function emptyView() {
    return emptyState({
        title: "No orders yet",
        message: "When you place an order it will appear here with its status, total and receipt.",
        iconName: "receipt",
        action: button("Browse the menu", { href: "/menu.html" }),
    });
}

function historyView(model) {
    return h(
        "section",
        { "aria-labelledby": "history-heading" },
        h(
            "div.section-heading",
            null,
            h("h2.mb-0", { id: "history-heading", text: "Your orders" }),
            h("span.text-muted", { "data-field": "order-count", text: model.countLabel }),
        ),
        h("ol.order-list.order-list--history", null, model.orders.map(orderItem)),
    );
}

function orderItem(order) {
    const headingId = `order-${order.id}-heading`;
    return h(
        "li.order-list__item",
        { "data-order-id": order.id, "data-outcome": order.outcome },
        h(
            "article.history-order",
            { "aria-labelledby": headingId },
            h(
                "div.history-order__head",
                null,
                h("h3.order-list__number", { id: headingId, text: order.number }),
                h("span.text-muted.history-order__items", { text: order.itemLabel }),
            ),
            h(
                "dl.order-list__details",
                null,
                h("div", null, h("dt", { text: "Placed" }), h("dd", null, h("time", { datetime: order.placedAtIso || null, text: order.placedAt }))),
                h("div", null, h("dt", { text: "Total" }), h("dd.price", { "data-field": "total", text: order.total })),
                h("div", null, h("dt", { text: "Order status" }), h("dd", null, orderStatusBadge(order.status))),
                h(
                    "div",
                    null,
                    h("dt", { text: "Payment" }),
                    h("dd", null, order.paymentStatusCode ? paymentStatusBadge(order.paymentStatusCode) : h("span.status.status--neutral", { text: order.paymentLabel })),
                ),
                h(
                    "div",
                    null,
                    h("dt", { text: "Receipt" }),
                    order.receiptNumber
                        ? h("dd.mono", { "data-field": "receipt", text: order.receiptNumber })
                        : h("dd.text-muted", { "data-field": "receipt", text: "Not issued" }),
                ),
            ),
            order.nextStep && h(`p.history-order__note.history-order__note--${order.nextStep.tone}`, { text: order.nextStep.text }),
            h(
                "div.history-order__actions",
                null,
                h("a.btn.btn--secondary.btn--sm", { href: order.href, "aria-label": `View order ${order.number}`, text: "View order" }),
            ),
        ),
    );
}

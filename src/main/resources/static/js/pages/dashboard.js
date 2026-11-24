/**
 * Customer dashboard (Milestone 3, F2): GET /api/dashboard rendered as account, cart and recent-order panels.
 * Data shaping lives in ../dashboard-model.js (unit-tested); this module builds the DOM with shared components.
 */
import { initLayout, api } from "../layout.js";
import { dashboardModel } from "../dashboard-model.js";
import { h, replace } from "../ui/dom.js";
import { button, emptyState, errorState, notice, orderStatusBadge } from "../ui/components.js";

if (initLayout()) {
    const region = document.getElementById("dashboard");
    load(region);
}

async function load(region) {
    replace(region, loadingView());
    region.setAttribute("aria-busy", "true");
    try {
        const model = dashboardModel(await api.dashboard());
        document.getElementById("dashboard-title").textContent = `Welcome back, ${model.account.firstName}`;
        replace(region, dashboardView(model));
    } catch (error) {
        if (error?.isUnauthorized) return; // layout.js is already redirecting to the login page
        replace(region, failureView(error, () => load(region)));
    } finally {
        region.removeAttribute("aria-busy");
    }
}

function loadingView() {
    return h(
        "div",
        null,
        h("p.visually-hidden", { role: "status", text: "Loading your dashboard…" }),
        h(
            "div.dashboard__summary",
            { "aria-hidden": "true" },
            [0, 1].map(() => h("div.card", null, h("div.card__body", null, h("div.skeleton.skeleton--title"), h("div.skeleton.skeleton--line"), h("div.skeleton.skeleton--line", { style: { width: "50%" } })))),
        ),
        h("div.skeleton.skeleton--card.mt-6", { "aria-hidden": "true" }),
    );
}

function failureView(error, retry) {
    if (error?.isForbidden) {
        return errorState({
            title: "This dashboard is for customer accounts",
            message: "You're signed in with a staff account. Staff tools arrive in a later milestone.",
        });
    }
    return errorState({ title: "We couldn't load your dashboard", message: error?.message, onRetry: retry });
}

function dashboardView(model) {
    return h(
        "div",
        null,
        h("div.dashboard__summary", null, accountCard(model.account), cartCard(model.cart)),
        recentOrders(model.orders),
    );
}

function accountCard(account) {
    return h(
        "section.card",
        { "aria-labelledby": "account-heading" },
        h(
            "div.card__body",
            null,
            h("h2.card__title", { id: "account-heading", text: "Account" }),
            h(
                "dl.meta-list",
                null,
                h("div", null, h("dt", { text: "Name" }), h("dd", { "data-field": "name", text: account.name })),
                h("div", null, h("dt", { text: "E-mail" }), h("dd", { "data-field": "email", text: account.email })),
            ),
        ),
    );
}

function cartCard(cart) {
    const body = cart.isEmpty
        ? [
            h("p.dashboard__empty-cart", { "data-field": "cart-empty", text: "Your cart is empty." }),
            h("p.text-muted.mb-0", { text: "Browse the menu to start an order." }),
        ]
        : [
            h(
                "dl.meta-list.meta-list--figures",
                null,
                h("div", null, h("dt", { text: "Items" }), h("dd", { "data-field": "item-count", text: cart.itemLabel })),
                h("div", null, h("dt", { text: "Subtotal" }), h("dd.price", { "data-field": "subtotal", text: cart.subtotal })),
            ),
            cart.hasUnavailableItems &&
                notice("Some items in your cart are no longer available. Remove them before checking out.", { tone: "warning" }),
        ];
    return h(
        "section.card",
        { "aria-labelledby": "cart-heading" },
        h("div.card__body", null, h("h2.card__title", { id: "cart-heading", text: "Your cart" }), ...body),
        h(
            "div.card__footer",
            null,
            cart.isEmpty ? button("Browse the menu", { size: "sm", href: "/menu.html" }) : h("span"),
            button(cart.isEmpty ? "Go to cart" : "View cart", { variant: cart.isEmpty ? "ghost" : "primary", size: "sm", href: "/cart.html" }),
        ),
    );
}

function recentOrders(orders) {
    const heading = h(
        "div.section-heading",
        null,
        h("h2.mb-0", { id: "orders-heading", text: "Recent orders" }),
        orders.length > 0 && h("a", { href: "/orders.html", text: "View all orders" }),
    );
    const content =
        orders.length === 0
            ? emptyState({
                level: 3,
                title: "No orders yet",
                message: "When you place an order it will appear here with its status and receipt.",
                iconName: "receipt",
                action: button("Browse the menu", { variant: "secondary", href: "/menu.html" }),
            })
            : h("ol.order-list", null, orders.map(orderItem));
    return h("section.dashboard__orders", { "aria-labelledby": "orders-heading" }, heading, content);
}

function orderItem(order) {
    return h(
        "li.order-list__item",
        { "data-order-id": order.id },
        h("h3.order-list__number", null, h("a", { href: order.href, text: order.number, "aria-label": `Order ${order.number}` })),
        h(
            "dl.order-list__details",
            null,
            h("div", null, h("dt", { text: "Placed" }), h("dd", null, h("time", { datetime: order.placedAtIso || null, text: order.placedAt }))),
            h("div", null, h("dt", { text: "Total" }), h("dd.price", { text: order.total })),
            h("div", null, h("dt", { text: "Status" }), h("dd", null, orderStatusBadge(order.status))),
            h(
                "div",
                null,
                h("dt", { text: "Receipt" }),
                order.receiptNumber
                    ? h("dd.mono", { "data-field": "receipt", text: order.receiptNumber })
                    : h("dd.text-muted", { "data-field": "receipt", text: "Not issued yet" }),
            ),
        ),
    );
}

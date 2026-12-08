/**
 * Muse Café reusable UI components (Milestone 3, F1). Each returns a DOM node styled by components.css.
 */
import { h, icon, ICONS } from "./dom.js";
import { orderStatus, paymentStatus } from "../format.js";

/**
 * @param {string} label
 * @param {{variant?: "primary"|"secondary"|"ghost"|"accent", size?: "sm", block?: boolean,
 *          href?: string, type?: string, onClick?: Function, disabled?: boolean}} [options]
 */
export function button(label, { variant = "primary", size, block, href, type = "button", onClick, disabled } = {}) {
    const classes = ["btn", variant !== "primary" && `btn--${variant}`, size && `btn--${size}`, block && "btn--block"]
        .filter(Boolean)
        .join(" ");
    if (href) return h("a", { class: classes, href, text: label });
    return h("button", { class: classes, type, disabled, onClick, text: label });
}

/** Marks a button as busy (spinner, disabled) while a promise runs; restores it afterwards. */
export async function withBusy(buttonEl, work) {
    buttonEl.setAttribute("aria-busy", "true");
    buttonEl.disabled = true;
    try {
        return await work();
    } finally {
        buttonEl.removeAttribute("aria-busy");
        buttonEl.disabled = false;
    }
}

/** Order status badge (AWAITING_PAYMENT, PAYMENT_PENDING, PAID, or anything else as neutral). */
export function orderStatusBadge(code) {
    const { label, tone } = orderStatus(code);
    return h(`span.status.status--${tone}`, { dataset: { status: code ?? "" }, text: label });
}

/** Payment status badge (PENDING, COMPLETED, FAILED, …). */
export function paymentStatusBadge(code) {
    const { label, tone } = paymentStatus(code);
    return h(`span.status.status--${tone}`, { dataset: { status: code ?? "" }, text: label });
}

/** Inline notice. tone: info | success | warning | error. */
export function notice(message, { tone = "info", title } = {}) {
    return h(
        `div.notice.notice--${tone}`,
        { role: tone === "error" ? "alert" : "status" },
        h("div.notice__body", null, title && h("strong.notice__title", { text: title }), h("p", { text: message })),
    );
}

/** Loading indicator with a visible label. */
export function loading(label = "Loading…") {
    return h("div.loading", { role: "status", "aria-live": "polite" }, h("span.spinner", { "aria-hidden": "true" }), h("span", { text: label }));
}

/** Skeleton placeholder cards for content that is on its way. */
export function skeletonCards(count = 3) {
    return h(
        "div.grid",
        { "aria-hidden": "true" },
        Array.from({ length: count }, () =>
            h("div.card", null, h("div.card__body", null, h("div.skeleton.skeleton--title"), h("div.skeleton.skeleton--line"), h("div.skeleton.skeleton--line", { style: { width: "40%" } }))),
        ),
    );
}

/**
 * Empty state: nothing to show yet, with an optional call to action. `level` is the heading level: 2 directly under
 * the page's h1, 3 inside a section that already has an h2 (so headings never skip a level).
 */
export function emptyState({ title, message, action, iconName = "leaf", level = 2 }) {
    return h(
        "div.state",
        null,
        icon(ICONS[iconName] ?? ICONS.leaf, { className: "state__icon" }),
        h(`h${level}.state__title`, { text: title }),
        message && h("p.state__message", { text: message }),
        action && h("div.state__actions", null, action),
    );
}

/** Error state for a failed load, with an optional retry. `level` as for emptyState. */
export function errorState({ title = "Something went wrong", message, onRetry, level = 2 }) {
    return h(
        "div.state.state--error",
        { role: "alert" },
        icon(ICONS.alert, { className: "state__icon" }),
        h(`h${level}.state__title`, { text: title }),
        message && h("p.state__message", { text: message }),
        onRetry && h("div.state__actions", null, button("Try again", { variant: "secondary", onClick: onRetry })),
    );
}

let toastRegion;

/** Transient notification in the corner of the screen, announced to screen readers. */
export function toast(message, { tone = "info", duration = 4000 } = {}) {
    if (!toastRegion || !toastRegion.isConnected) {
        toastRegion = h("div.toasts", { role: "status", "aria-live": "polite" });
        document.body.append(toastRegion);
    }
    const el = h(`div.toast.toast--${tone}`, { text: message });
    toastRegion.append(el);
    setTimeout(() => el.remove(), duration);
    return el;
}

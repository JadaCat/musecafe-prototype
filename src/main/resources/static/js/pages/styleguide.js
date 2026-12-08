/**
 * Design-system reference page (Milestone 3, F1): renders the palette and every JS-built component
 * with sample data, so the styles can be reviewed in one place. Development aid, not linked from the nav.
 */
import { initLayout } from "../layout.js";
import { h, replace } from "../ui/dom.js";
import {
    button, emptyState, errorState, loading, notice, orderStatusBadge, paymentStatusBadge, skeletonCards, toast,
} from "../ui/components.js";
import { formatDateTime, formatMoney } from "../format.js";

const PALETTE = [
    ["Espresso", ["900", "800", "700", "500"]],
    ["Cream", ["50", "100", "200", "300"]],
    ["Sage", ["100", "300", "500", "700"]],
    ["Terracotta", ["100", "500", "700"]],
    ["Caramel", ["100", "400", "600"]],
];

function swatches() {
    const styles = getComputedStyle(document.documentElement);
    return PALETTE.map(([name, shades]) =>
        h(
            "div.stack",
            null,
            h("h3", { text: name }),
            h(
                "div.grid.swatches",
                null,
                shades.map((shade) => {
                    const variable = `--${name.toLowerCase()}-${shade}`;
                    return h(
                        "div.swatch",
                        null,
                        h("div.swatch__color", { style: { background: `var(${variable})` } }),
                        h("div.swatch__label", null, h("strong", { text: `${name} ${shade}` }), h("code", { text: `${variable} ${styles.getPropertyValue(variable).trim()}` })),
                    );
                }),
            ),
        ),
    );
}

function fill(id, ...nodes) {
    const el = document.getElementById(id);
    if (el) replace(el, ...nodes);
}

if (initLayout()) {
    fill("sg-palette", ...swatches());

    fill(
        "sg-buttons",
        h(
            "div.cluster",
            null,
            button("Primary"),
            button("Accent", { variant: "accent" }),
            button("Secondary", { variant: "secondary" }),
            button("Ghost", { variant: "ghost" }),
            button("Small", { size: "sm" }),
            button("Disabled", { disabled: true }),
            (() => {
                const busy = button("Working");
                busy.setAttribute("aria-busy", "true");
                busy.disabled = true;
                return busy;
            })(),
        ),
    );

    fill(
        "sg-status",
        h("div.cluster", null, ["AWAITING_PAYMENT", "PAYMENT_PENDING", "PAID", "SOMETHING_NEW"].map(orderStatusBadge)),
        h("div.cluster.mt-5", null, ["PENDING", "COMPLETED", "FAILED", "REFUNDED"].map(paymentStatusBadge)),
    );

    fill(
        "sg-notices",
        h(
            "div.stack",
            null,
            notice("Your cart was updated.", { tone: "success", title: "Saved" }),
            notice("Payment is being confirmed. We'll update this page when it's done.", { tone: "info" }),
            notice("One item is no longer available. Remove it to check out.", { tone: "warning" }),
            notice("Card declined (simulated). Try another card.", { tone: "error", title: "Payment failed" }),
            h("div", null, button("Show a toast", { variant: "secondary", onClick: () => toast("Added Cappuccino to your cart.", { tone: "success" }) })),
        ),
    );

    fill("sg-loading", loading("Loading the menu…"), skeletonCards(3));

    fill(
        "sg-states",
        h(
            "div.grid",
            null,
            emptyState({ level: 3, title: "Your cart is empty", message: "Pick something from the menu to get started.", iconName: "bag", action: button("Browse the menu", { href: "/menu.html" }) }),
            errorState({ level: 3, title: "We couldn't load your orders", message: "We couldn't reach Muse Café. Check your connection and try again.", onRetry: () => toast("Retrying…") }),
        ),
    );

    fill("sg-format", h("p", null, h("code", { text: 'formatMoney("1234.5")' }), ` → ${formatMoney("1234.5")} · `, h("code", { text: 'formatDateTime("2026-11-24T09:05:00")' }), ` → ${formatDateTime("2026-11-24T09:05:00")}`));
}

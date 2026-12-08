/**
 * Café menu page (Milestone 3, F3): GET /api/menu grouped by category, category filters, add to cart.
 * Grouping and filtering live in ../menu-model.js and the add-to-cart rules in ../cart-actions.js (both
 * unit-tested); this module renders them with the shared components.
 */
import { initLayout, api, loginUrl } from "../layout.js";
import { session } from "../session.js";
import { ALL, filterOptions, filterSummary, groupMenu, markUnavailable, normaliseFilter, visibleCategories } from "../menu-model.js";
import { createAddToCart } from "../cart-actions.js";
import { h, replace } from "../ui/dom.js";
import { button, emptyState, errorState, notice, withBusy } from "../ui/components.js";
import { pluralize } from "../format.js";

const els = {
    hint: document.getElementById("menu-account-hint"),
    filters: document.getElementById("menu-filters"),
    summary: document.getElementById("menu-summary"),
    cartStatus: document.getElementById("menu-cart-status"),
    content: document.getElementById("menu-content"),
};

let menu = null;
let filter = normaliseFilter(new URLSearchParams(location.search).get("category"));

const cart = createAddToCart({
    api,
    session,
    navigate: (url) => location.assign(url),
    // Come back to the menu, on the same filter, scrolled to the item the visitor wanted.
    returnTo: (item) => `${menuUrl(filter)}#item-${encodeURIComponent(item.id)}`,
});

if (initLayout()) {
    renderAccountHint();
    load();
}

/* ---------- Loading ---------- */

async function load() {
    els.filters.replaceChildren();
    els.summary.textContent = "";
    replace(els.content, loadingView());
    els.content.setAttribute("aria-busy", "true");
    try {
        menu = groupMenu(await api.menu());
        render();
        focusRequestedItem();
    } catch (error) {
        replace(els.content, failureView(error));
    } finally {
        els.content.removeAttribute("aria-busy");
    }
}

function loadingView() {
    return h(
        "div",
        null,
        h("p.loading", { role: "status" }, h("span.spinner", { "aria-hidden": "true" }), h("span", { text: "Loading the menu…" })),
        h(
            "div.grid.menu__grid",
            { "aria-hidden": "true" },
            Array.from({ length: 6 }, () =>
                h("div.card", null, h("div.card__body", null, h("div.skeleton.skeleton--title"), h("div.skeleton.skeleton--line", { style: { width: "35%" } }))),
            ),
        ),
    );
}

function failureView(error) {
    const offline = error?.isNetwork;
    return errorState({
        title: offline ? "We couldn't reach Muse Café" : "The menu isn't available right now",
        message: offline
            ? "Check your internet connection, then try again."
            : "Something went wrong on our side while loading the menu. Please try again in a moment.",
        onRetry: load,
    });
}

/* ---------- Rendering ---------- */

function render() {
    if (menu.itemCount === 0) {
        els.filters.replaceChildren();
        els.summary.textContent = "";
        replace(
            els.content,
            emptyState({ title: "The menu is being written", message: "Nothing is on the menu right now. Please check back soon.", iconName: "cup" }),
        );
        return;
    }
    renderFilters();
    renderContent();
}

function renderFilters() {
    const options = filterOptions(menu);
    const toolbar = h(
        "div.filters",
        { role: "toolbar", "aria-label": "Filter the menu by category", "aria-controls": "menu-content" },
        options.map((option) =>
            h(
                "button.filters__option",
                {
                    type: "button",
                    "data-filter": option.slug,
                    "aria-pressed": String(option.slug === filter),
                    tabindex: option.slug === filter || (!options.some((o) => o.slug === filter) && option.slug === ALL) ? "0" : "-1",
                    onClick: () => selectFilter(option.slug),
                },
                h("span", { text: option.label }),
                h("span.filters__count", null, String(option.count), h("span.visually-hidden", { text: option.count === 1 ? " item" : " items" })),
            ),
        ),
    );
    toolbar.addEventListener("keydown", onToolbarKey);
    replace(els.filters, toolbar);
}

// WAI-ARIA toolbar: arrow keys move between filters (Home/End to the ends); Tab leaves the toolbar.
function onToolbarKey(event) {
    const buttons = [...event.currentTarget.querySelectorAll("button")];
    const index = buttons.indexOf(document.activeElement);
    if (index < 0) return;
    const moves = { ArrowRight: index + 1, ArrowDown: index + 1, ArrowLeft: index - 1, ArrowUp: index - 1, Home: 0, End: buttons.length - 1 };
    if (!(event.key in moves)) return;
    event.preventDefault();
    const next = buttons[(moves[event.key] + buttons.length) % buttons.length];
    buttons.forEach((b) => (b.tabIndex = b === next ? 0 : -1));
    next.focus();
}

function selectFilter(slug) {
    filter = normaliseFilter(slug);
    history.replaceState(null, "", menuUrl(filter));
    for (const b of els.filters.querySelectorAll("button[data-filter]")) {
        const active = b.dataset.filter === filter;
        b.setAttribute("aria-pressed", String(active));
        b.tabIndex = active ? 0 : -1;
    }
    renderContent();
}

function renderContent() {
    const shown = visibleCategories(menu, filter);
    els.summary.textContent = filterSummary(menu, filter);
    if (shown.length === 0) {
        replace(
            els.content,
            emptyState({
                title: "Nothing in this category right now",
                message: "This category has no items on today's menu. Have a look at everything else we're serving.",
                iconName: "leaf",
                action: button("Show all items", { variant: "secondary", onClick: () => { selectFilter(ALL); els.filters.querySelector('[data-filter="all"]')?.focus(); } }),
            }),
        );
        return;
    }
    replace(els.content, ...shown.map(categorySection));
}

function categorySection(category) {
    const headingId = `category-${category.slug}`;
    return h(
        "section.menu__category",
        { "aria-labelledby": headingId, "data-category": category.slug },
        h(
            "div.section-heading",
            null,
            h("h2.mb-0", { id: headingId, text: category.name }),
            h("span.text-muted.menu__category-count", { text: pluralize(category.items.length, "item") }),
        ),
        h("ul.grid.menu__grid", { role: "list" }, category.items.map((item) => h("li", null, itemCard(item)))),
    );
}

function itemCard(item) {
    const id = `item-${item.id}`;
    const nameId = `${id}-name`;
    const noteId = `${id}-note`;
    const add = button("Add to cart", { size: "sm", variant: "accent" });
    add.dataset.addItem = item.id;
    add.setAttribute("aria-describedby", item.orderable ? nameId : `${nameId} ${noteId}`);
    if (item.orderable) {
        add.addEventListener("click", () => onAdd(item, add));
    } else {
        add.disabled = true;
        add.textContent = "Unavailable";
    }
    return h(
        "article.card.menu-item",
        { id, "data-item-id": item.id, "data-available": String(item.orderable), class: item.orderable ? null : "menu-item--unavailable" },
        h(
            "div.card__body",
            null,
            h("div.menu-item__row", null, h("h3.menu-item__name", { id: nameId, text: item.name }), h("span.price", { text: item.price })),
            item.orderable
                ? h("span.status.status--success.menu-item__availability", { text: "Available" })
                : h("span.status.status--neutral.menu-item__availability", { text: "Unavailable" }),
            !item.orderable && h("p.menu-item__note", { id: noteId, text: "Currently unavailable. Check back soon." }),
        ),
        h("div.card__footer.menu-item__footer", null, add),
    );
}

/* ---------- Add to cart ---------- */

async function onAdd(item, add) {
    if (cart.isPending(item.id)) return; // repeated clicks while a request runs do nothing
    const label = add.textContent;
    add.textContent = "Adding…";
    let result;
    try {
        result = await withBusy(add, () => cart.add(item));
    } finally {
        add.textContent = label;
    }

    if (result.status === "added") {
        showCartStatus(
            notice(
                `${item.name} was added to your cart.${result.itemCount ? ` You now have ${pluralize(result.itemCount, "item")}.` : ""}`,
                { tone: "success", title: "Added to cart" },
            ),
            button("View cart", { size: "sm", href: "/cart.html" }),
        );
        add.textContent = "Added ✓";
        setTimeout(() => { if (add.isConnected && add.textContent === "Added ✓") add.textContent = label; }, 2000);
    } else if (result.status === "unavailable") {
        menu = markUnavailable(menu, item.id);
        const card = document.getElementById(`item-${item.id}`);
        card?.replaceWith(itemCard({ ...item, orderable: false }));
        showCartStatus(notice(result.message, { tone: "warning", title: "Not added" }));
    } else if (result.status === "error") {
        showCartStatus(notice(result.message, { tone: "error", title: "Not added" }));
    }
    // "redirect": the page is navigating to the login page; "busy": ignored.
}

function showCartStatus(message, action) {
    // The container is the persistent polite live region; the notice must not be a second one.
    message.removeAttribute("role");
    replace(els.cartStatus, h("div.menu__cart-status-inner", null, message, action && h("div.menu__cart-status-action", null, action)));
}

/* ---------- Account hint, URLs, deep links ---------- */

function renderAccountHint() {
    if (session.isSignedIn()) return;
    const signIn = h("a", { href: loginUrl(menuUrl(filter)), text: "Sign in" });
    const register = h("a", { href: `${loginUrl(menuUrl(filter))}#register`, text: "create an account" });
    replace(els.hint, h("p.notice.notice--info.menu__hint", null, h("span", null, signIn, " or ", register, " to add items to your cart. Browsing is open to everyone.")));
}

function menuUrl(selected) {
    return selected && selected !== ALL ? `/menu.html?category=${encodeURIComponent(selected)}` : "/menu.html";
}

// After signing in from an Add to cart button, the visitor comes back to /menu.html#item-<id>.
function focusRequestedItem() {
    const match = /^#item-(.+)$/.exec(location.hash);
    if (!match) return;
    const card = document.getElementById(`item-${decodeURIComponent(match[1])}`);
    if (!card) return;
    card.classList.add("menu-item--highlight");
    card.scrollIntoView({ block: "center" });
    card.querySelector("button")?.focus({ preventScroll: true });
}

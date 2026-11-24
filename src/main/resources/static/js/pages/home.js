/** Landing page (Milestone 3, F1): the shell plus a live preview of the menu from GET /api/menu. */
import { initLayout, api } from "../layout.js";
import { session } from "../session.js";
import { h, replace } from "../ui/dom.js";
import { button, emptyState, errorState, skeletonCards } from "../ui/components.js";
import { formatMoney } from "../format.js";

const PREVIEW_COUNT = 3;

function menuCard(item) {
    return h(
        "article.card.card--interactive.menu-preview__item",
        null,
        h(
            "div.card__body",
            null,
            h("span.tag", { text: item.categoryName }),
            h("div.menu-preview__row", null, h("h3.card__title.mb-0", { text: item.name }), h("span.price", { text: formatMoney(item.price) })),
        ),
    );
}

async function loadPreview(region) {
    replace(region, skeletonCards(PREVIEW_COUNT));
    region.setAttribute("aria-busy", "true");
    try {
        const items = await api.menu();
        if (!items || items.length === 0) {
            replace(region, emptyState({ level: 3, title: "The menu is being written", message: "Nothing is on the menu right now. Please check back soon.", iconName: "cup" }));
            return;
        }
        replace(region, h("div.grid", null, items.slice(0, PREVIEW_COUNT).map(menuCard)));
    } catch (error) {
        replace(region, errorState({ level: 3, title: "We couldn't load the menu", message: error.message, onRetry: () => loadPreview(region) }));
    } finally {
        region.removeAttribute("aria-busy");
    }
}

if (initLayout()) {
    // The hero's account button follows the sign-in state, like the header does.
    const account = document.getElementById("hero-account");
    if (account && session.isSignedIn()) {
        account.textContent = "Go to your dashboard";
        account.setAttribute("href", "/dashboard.html");
    }
    const region = document.getElementById("menu-preview");
    if (region) loadPreview(region);
    document.getElementById("menu-preview-action")?.append(button("See the full menu", { variant: "secondary", href: "/menu.html" }));
}

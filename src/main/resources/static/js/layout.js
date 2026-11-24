/**
 * Muse Café shared page shell (Milestone 3, F1).
 *
 * Every page has <body data-page="…"> with an empty <div id="site-header"></div>, <main id="main">
 * and <div id="site-footer"></div>. initLayout() fills in the skip link, header, navigation and
 * footer, guards protected pages (<body data-auth="required">) and sends the user to the login page
 * after any 401 from the API client.
 */
import { h, icon, ICONS, replace } from "./ui/dom.js";
import { button, toast } from "./ui/components.js";
import { session } from "./session.js";
import { createApiClient, createEndpoints } from "./api.js";

export const UNAUTHORIZED_EVENT = "musecafe:unauthorized";

/** The shared API client every page uses. A 401 clears the session and fires UNAUTHORIZED_EVENT. */
export const client = createApiClient({
    fetch: (...args) => globalThis.fetch(...args),
    tokenStore: session,
    onUnauthorized: (error) => window.dispatchEvent(new CustomEvent(UNAUTHORIZED_EVENT, { detail: error })),
});
export const api = createEndpoints(client);

const NAV = [
    { page: "menu", href: "/menu.html", label: "Menu" },
    { page: "dashboard", href: "/dashboard.html", label: "Dashboard", auth: true },
    { page: "orders", href: "/orders.html", label: "Orders", auth: true },
    { page: "cart", href: "/cart.html", label: "Cart", auth: true },
];

/** Login page URL that returns to the current page afterwards. */
export function loginUrl(next = location.pathname + location.search) {
    return `/login.html?next=${encodeURIComponent(next)}`;
}

/** Only same-site paths are accepted as a post-login destination. */
export function safeNext(value, fallback = "/dashboard.html") {
    return typeof value === "string" && value.startsWith("/") && !value.startsWith("//") ? value : fallback;
}

function brandMark() {
    const img = h("img.brand__mark", { src: "/assets/logo.svg", alt: "", width: 32, height: 32 });
    return img;
}

function header(currentPage) {
    const signedIn = session.isSignedIn();
    const navId = "site-nav";
    const toggle = h(
        "button.icon-btn.nav-toggle",
        { type: "button", "aria-expanded": "false", "aria-controls": navId, "aria-label": "Open menu" },
        icon(ICONS.menu),
    );
    const nav = h(
        "nav.site-nav",
        { id: navId, "aria-label": "Main" },
        h(
            "ul.site-nav__list",
            null,
            NAV.filter((item) => !item.auth || signedIn).map((item) =>
                h(
                    "li",
                    null,
                    h("a.site-nav__link", { href: item.href, "aria-current": item.page === currentPage ? "page" : null, text: item.label }),
                ),
            ),
        ),
        h("div.site-nav__account", null, ...accountControls(signedIn)),
    );

    toggle.addEventListener("click", () => {
        const open = toggle.getAttribute("aria-expanded") !== "true";
        toggle.setAttribute("aria-expanded", String(open));
        toggle.setAttribute("aria-label", open ? "Close menu" : "Open menu");
        replace(toggle, icon(open ? ICONS.close : ICONS.menu));
        nav.dataset.open = String(open);
    });
    document.addEventListener("keydown", (event) => {
        if (event.key === "Escape" && nav.dataset.open === "true") {
            toggle.click();
            toggle.focus();
        }
    });

    return h(
        "header.site-header",
        null,
        h(
            "div.container.site-header__inner",
            null,
            h("a.brand", { href: "/", "aria-label": "Muse Café home" }, brandMark(), h("span", { text: "Muse Café" }), h("span.brand__tagline", { text: "Café & creative studio" })),
            toggle,
            nav,
        ),
    );
}

function accountControls(signedIn) {
    if (!signedIn) {
        return [button("Sign in", { variant: "secondary", size: "sm", href: loginUrl() })];
    }
    const name = session.get()?.displayName;
    const signOut = button("Sign out", { variant: "ghost", size: "sm" });
    signOut.addEventListener("click", async () => {
        signOut.disabled = true;
        try {
            await api.logout();
        } catch {
            /* the session is cleared locally whatever the server says */
        }
        session.clear();
        location.assign("/");
    });
    return [name && h("span.site-nav__greeting", { text: `Hello, ${name}` }), signOut];
}

function footer() {
    return h(
        "footer.site-footer",
        null,
        h(
            "div.container.site-footer__inner",
            null,
            h("div", null, h("div.site-footer__brand", { text: "Muse Café" }), h("p.mb-0", { text: "Specialty coffee and a quiet place to make things." })),
            h("p.mb-0", null, "Prototype · Milestone 3 · ", h("a", { href: "/styleguide.html", text: "Design system" })),
        ),
    );
}

/**
 * Renders the shell. Returns false (and redirects) when a protected page is opened without a session.
 * @returns {boolean} whether the page should go on to render its content
 */
export function initLayout() {
    const body = document.body;
    const currentPage = body.dataset.page ?? "";

    if (body.dataset.auth === "required" && !session.isSignedIn()) {
        location.replace(loginUrl());
        return false;
    }

    body.prepend(h("a.skip-link", { href: "#main", text: "Skip to content" }));
    document.getElementById("site-header")?.replaceWith(header(currentPage));
    document.getElementById("site-footer")?.replaceWith(footer());

    window.addEventListener(UNAUTHORIZED_EVENT, () => {
        if (body.dataset.auth === "required") {
            location.replace(`${loginUrl()}&expired=1`);
        } else {
            toast("Your session has ended. Please sign in again.", { tone: "info" });
            document.querySelector(".site-header")?.replaceWith(header(currentPage));
        }
    });
    return true;
}

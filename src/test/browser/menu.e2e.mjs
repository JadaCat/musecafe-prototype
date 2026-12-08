/**
 * Browser test for Milestone 3 F3: the public café menu, category filters and add to cart, in real Chromium at
 * desktop, tablet and mobile sizes. Real API for the main flows; mocked responses (page.route) only for states
 * the live backend cannot produce on demand (unavailable items, 409 races, failures, slow and empty menus).
 *
 * Needs a running application on a throwaway database (never ./data) and Playwright with Chromium:
 *   java -jar target/musecafe-prototype-0.1.0-SNAPSHOT.jar --server.port=18080 \
 *        --spring.datasource.url=jdbc:h2:file:./target/demo-f3/musecafe
 *   BASE_URL=http://localhost:18080 SCREENSHOT_DIR=target/demo-f3/shots node src/test/browser/menu.e2e.mjs
 *
 * Exits 1 if any check fails.
 */
import { createRequire } from "node:module";
import { mkdirSync } from "node:fs";

const require = createRequire(import.meta.url);
const { chromium, devices } = require("playwright");

const BASE = (process.env.BASE_URL ?? "http://localhost:8080").replace(/\/$/, "");
const SHOTS = process.env.SCREENSHOT_DIR ?? "";
if (SHOTS) mkdirSync(SHOTS, { recursive: true });

const results = [];
function check(name, condition, detail = "") {
    results.push({ name, ok: Boolean(condition), detail });
    console.log(`${condition ? "PASS" : "FAIL"}  ${name}${detail ? `  (${detail})` : ""}`);
}
const path = (page) => { const u = new URL(page.url()); return u.pathname + u.search + u.hash; };
const shot = async (page, name, fullPage = true) => { if (SHOTS) await page.screenshot({ path: `${SHOTS}/${name}.png`, fullPage }); };
const overflow = (page) => page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
const json = (status, body) => ({ status, contentType: "application/json", body: JSON.stringify(body) });

async function menuState(page) {
    return page.evaluate(() => ({
        filters: [...document.querySelectorAll("[data-filter]")].map((b) => ({ slug: b.dataset.filter, label: b.firstChild.textContent, pressed: b.getAttribute("aria-pressed"), tab: b.tabIndex })),
        sections: [...document.querySelectorAll(".menu__category")].map((s) => s.querySelector("h2").textContent),
        cards: document.querySelectorAll(".menu-item").length,
        summary: document.getElementById("menu-summary").textContent,
    }));
}

async function run(label, contextOptions) {
    const browser = await chromium.launch();
    const context = await browser.newContext(contextOptions);
    const page = await context.newPage();
    const consoleText = [];
    page.on("console", (m) => consoleText.push(`${m.type()}: ${m.text()}`));
    page.on("pageerror", (e) => consoleText.push(`pageerror: ${e.message}`));
    const { width, height } = contextOptions.viewport;
    console.log(`\n=== ${label} (${width}x${height}) ===`);

    // Expected menu straight from the API, so nothing below hard-codes categories.
    const apiMenu = await (await fetch(`${BASE}/api/menu`)).json();
    const items = apiMenu.data;
    const categories = [...new Set(items.map((i) => i.categoryName))];

    // 1. Public access.
    await page.goto(`${BASE}/menu.html`, { waitUntil: "networkidle" });
    let state = await menuState(page);
    check(`${label}: menu is public (no redirect) with a heading`, path(page) === "/menu.html" && (await page.textContent("h1")) === "The menu");
    check(`${label}: every API item is shown`, state.cards === items.length, `${state.cards}/${items.length}`);
    check(`${label}: one section per category, in API order`, JSON.stringify(state.sections) === JSON.stringify(categories), state.sections.join(" / "));
    check(`${label}: filters are All items + each category, All selected`,
        JSON.stringify(state.filters.map((f) => f.label)) === JSON.stringify(["All items", ...categories]) && state.filters[0].pressed === "true");
    const first = items[0];
    const firstCard = page.locator(`[data-item-id="${first.menuItemId}"]`);
    check(`${label}: cards show name, price and availability`,
        (await firstCard.locator(".menu-item__name").textContent()) === first.name &&
        (await firstCard.locator(".price").textContent()) === `$${first.price}` &&
        (await firstCard.locator(".menu-item__availability").textContent()) === "Available");
    check(`${label}: signed-out visitors see how to start ordering`, await page.getByText("to add items to your cart").isVisible());
    check(`${label}: filter toolbar is labelled`, (await page.getAttribute('[role="toolbar"]', "aria-label")) === "Filter the menu by category");
    check(`${label}: no horizontal overflow`, (await overflow(page)) === 0);
    if (label === "mobile") {
        const bar = await page.evaluate(() => {
            const filters = document.querySelector(".filters");
            return { height: document.querySelector(".menu__toolbar").offsetHeight, rows: new Set([...filters.children].map((b) => b.offsetTop)).size };
        });
        check(`${label}: filters stay on one scrollable row under the sticky header`, bar.rows === 1 && bar.height <= 90, `${bar.rows} row(s), ${bar.height}px`);
        await page.locator('[data-filter="all"]').focus();
        await page.keyboard.press("End");
        const lastVisible = await page.evaluate(() => {
            const r = document.activeElement.getBoundingClientRect();
            return r.left >= 0 && r.right <= window.innerWidth;
        });
        check(`${label}: keyboard focus scrolls the last filter into view`, lastVisible);
        await page.keyboard.press("Home");
    }
    await shot(page, `menu-${label}`);

    // 2. Category filtering without reloading.
    await page.evaluate(() => { window.__noReload = true; });
    const target = categories[2] ?? categories[0];
    await page.locator("[data-filter]", { hasText: target }).click();
    state = await menuState(page);
    const targetSlug = state.filters.find((f) => f.label === target).slug;
    const targetCount = items.filter((i) => i.categoryName === target).length;
    check(`${label}: choosing a category shows only that category`, state.sections.length === 1 && state.sections[0] === target && state.cards === targetCount, `${state.sections} ${state.cards}`);
    check(`${label}: the selected filter is indicated (aria-pressed)`, state.filters.filter((f) => f.pressed === "true").map((f) => f.label).join() === target);
    check(`${label}: filtering does not reload the page`, await page.evaluate(() => window.__noReload === true));
    check(`${label}: the filter is kept in the URL`, path(page) === `/menu.html?category=${targetSlug}`, path(page));
    check(`${label}: the change is announced`, state.summary === `Showing ${targetCount} item${targetCount === 1 ? "" : "s"} in ${target}.`, state.summary);
    await shot(page, `menu-filtered-${label}`, false);

    // 3. Keyboard: arrows move focus within the toolbar, Enter selects, focus is visible.
    await page.locator('[data-filter="all"]').focus();
    await page.keyboard.press("ArrowRight");
    const focused = await page.evaluate(() => document.activeElement.dataset.filter);
    const focusRing = await page.evaluate(() => getComputedStyle(document.activeElement).boxShadow);
    await page.keyboard.press("Enter");
    state = await menuState(page);
    check(`${label}: ArrowRight moves to the next filter`, focused === state.filters[1].slug, focused);
    check(`${label}: focused filter has a visible focus ring`, focusRing && focusRing !== "none", focusRing.slice(0, 40));
    check(`${label}: Enter selects the focused filter`, state.filters[1].pressed === "true" && state.sections.length === 1);
    check(`${label}: roving tabindex keeps one filter in the Tab order`, state.filters.filter((f) => f.tab === 0).length === 1);
    await page.keyboard.press("End");
    await page.keyboard.press(" ");
    state = await menuState(page);
    check(`${label}: End + Space selects the last category`, state.filters.at(-1).pressed === "true");
    await page.keyboard.press("Home");
    await page.keyboard.press("Enter");
    state = await menuState(page);
    check(`${label}: All items restores every category`, state.sections.length === categories.length && path(page) === "/menu.html");

    // 4. Deep links: a category from the URL, and an unknown category (empty-category state).
    await page.goto(`${BASE}/menu.html?category=${targetSlug}`, { waitUntil: "networkidle" });
    state = await menuState(page);
    check(`${label}: ?category= opens filtered`, state.sections.join() === target);
    await page.goto(`${BASE}/menu.html?category=smoothies`, { waitUntil: "networkidle" });
    check(`${label}: an empty category shows the empty-category state`, await page.getByRole("heading", { name: "Nothing in this category right now" }).isVisible());
    await page.getByRole("button", { name: "Show all items" }).click();
    state = await menuState(page);
    check(`${label}: Show all items recovers`, state.sections.length === categories.length);

    // 5. Signed out: Add to cart → login with return destination → back on the menu at that item.
    const email = `f3-${label}-${Date.now()}@example.com`;
    await page.evaluate(async (email) => {
        await fetch("/api/accounts", { method: "POST", headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ email, password: "correct horse", firstName: "Mia", lastName: "Menu" }) });
    }, email);
    const pick = items.find((i) => i.categoryName === target);
    await page.goto(`${BASE}/menu.html?category=${targetSlug}`, { waitUntil: "networkidle" });
    let posts = 0;
    page.on("request", (r) => { if (r.method() === "POST" && r.url().endsWith("/api/cart/items")) posts++; });
    await page.locator(`[data-item-id="${pick.menuItemId}"] [data-add-item]`).click();
    await page.waitForURL(/\/login\.html/);
    const expectedNext = `/menu.html?category=${targetSlug}#item-${pick.menuItemId}`;
    check(`${label}: signed-out Add to cart redirects to login with the return destination`,
        new URL(page.url()).searchParams.get("next") === expectedNext && posts === 0, decodeURIComponent(path(page)));
    await page.fill("#login-email", email);
    await page.fill("#login-password", "correct horse");
    await page.press("#login-password", "Enter");
    await page.waitForURL(/\/menu\.html/);
    await page.waitForSelector(".menu-item");
    check(`${label}: after signing in the customer is back on the menu, same filter`, path(page) === expectedNext, path(page));
    check(`${label}: the item they wanted is highlighted and focused`, await page.evaluate((id) =>
        document.getElementById(`item-${id}`).classList.contains("menu-item--highlight") && document.activeElement.dataset.addItem === id, pick.menuItemId));
    check(`${label}: the sign-in hint is gone once signed in`, !(await page.getByText("to add items to your cart").isVisible()));

    // 6. Authenticated add to cart, notification, View cart, screen-reader announcement.
    await page.locator(`[data-item-id="${pick.menuItemId}"] [data-add-item]`).click();
    await page.waitForSelector("#menu-cart-status .notice--success");
    const status = await page.textContent("#menu-cart-status");
    check(`${label}: success notification names the item and cart size`, status.includes(`${pick.name} was added to your cart`) && status.includes("You now have 1 item"), status.replace(/\s+/g, " ").trim());
    check(`${label}: View cart action links to the cart`, (await page.getByRole("link", { name: "View cart" }).getAttribute("href")) === "/cart.html");
    check(`${label}: the result is in a polite live region`, (await page.getAttribute("#menu-cart-status", "aria-live")) === "polite" && (await page.locator("#menu-cart-status [role]").count()) === 0);
    const cartAfter = await page.evaluate(async () => { const { api } = await import("/js/layout.js"); return api.cart(); });
    check(`${label}: the item is really in the cart (GET /api/cart)`, cartAfter.items.length === 1 && cartAfter.items[0].menuItemId === pick.menuItemId && cartAfter.items[0].quantity === 1);
    await shot(page, `menu-added-${label}`, false);

    // 7. Duplicate clicks while a request is in progress.
    posts = 0;
    await page.route("**/api/cart/items", async (r) => { await new Promise((x) => setTimeout(x, 700)); await r.continue(); });
    const addButton = page.locator(`[data-item-id="${pick.menuItemId}"] [data-add-item]`);
    await addButton.click();
    const busy = await addButton.getAttribute("aria-busy");
    await addButton.click({ force: true }).catch(() => {});
    await addButton.dispatchEvent("click");
    await page.waitForFunction(() => document.querySelector("#menu-cart-status")?.textContent.includes("You now have 2 items"));
    check(`${label}: repeated clicks send one request, button busy meanwhile`, posts === 1 && busy === "true", `${posts} request(s), aria-busy=${busy}`);
    await page.unroute("**/api/cart/items");

    // 8. Item becomes unavailable after the page loaded (409 from the cart API).
    const other = items.find((i) => i.menuItemId !== pick.menuItemId);
    await page.route("**/api/cart/items", (r) => r.fulfill(json(409, { error: { status: 409, message: `Menu item is not available: ${other.name}` } })));
    await page.goto(`${BASE}/menu.html`, { waitUntil: "networkidle" });
    await page.locator(`[data-item-id="${other.menuItemId}"] [data-add-item]`).click();
    await page.waitForSelector(`[data-item-id="${other.menuItemId}"][data-available="false"]`);
    check(`${label}: a 409 marks the card unavailable and explains why`,
        (await page.textContent("#menu-cart-status")).includes("has just become unavailable") &&
        (await page.locator(`[data-item-id="${other.menuItemId}"] [data-add-item]`).isDisabled()));
    await page.unroute("**/api/cart/items");

    // 9. Unavailable items from the API (orderable:false; the live endpoint filters these out, so mocked).
    const unavailable = { menuItemId: "unavailable-1", name: "Pumpkin Spice Latte", price: "5.25", categoryName: categories[1] ?? categories[0], orderable: false };
    await page.route("**/api/menu", (r) => r.fulfill(json(200, { data: [...items, unavailable] })));
    posts = 0;
    await page.goto(`${BASE}/menu.html`, { waitUntil: "networkidle" });
    const card = page.locator('[data-item-id="unavailable-1"]');
    const unavailableButton = card.locator("[data-add-item]");
    check(`${label}: unavailable item is shown clearly`,
        (await card.locator(".menu-item__availability").textContent()) === "Unavailable" && (await card.locator(".menu-item__note").textContent()).includes("Currently unavailable"));
    check(`${label}: its button is disabled and described by the explanation`,
        (await unavailableButton.isDisabled()) && (await unavailableButton.getAttribute("aria-describedby")).includes("unavailable-1-note"));
    await unavailableButton.dispatchEvent("click");
    await page.waitForTimeout(200);
    check(`${label}: an unavailable item is never sent to the cart API`, posts === 0);
    await card.scrollIntoViewIfNeeded();
    await shot(page, `menu-unavailable-${label}`, false);
    await page.unroute("**/api/menu");

    // 10. Loading, network error, server error, retry, empty menu.
    let release;
    const gate = new Promise((resolve) => { release = resolve; });
    await page.route("**/api/menu", async (r) => { await gate; await r.continue(); });
    await page.goto(`${BASE}/menu.html`, { waitUntil: "domcontentloaded" });
    await page.waitForSelector("#menu-content .spinner");
    check(`${label}: loading indicator while the menu loads`,
        (await page.getAttribute("#menu-content", "aria-busy")) === "true" && (await page.textContent('#menu-content [role="status"]')).includes("Loading the menu"));
    release();
    await page.waitForSelector(".menu-item");
    await page.unroute("**/api/menu");

    await page.route("**/api/menu", (r) => r.abort("internetdisconnected"));
    await page.goto(`${BASE}/menu.html`, { waitUntil: "networkidle" });
    check(`${label}: network failure shows the offline error state`, await page.getByRole("heading", { name: "We couldn't reach Muse Café" }).isVisible());
    await page.unroute("**/api/menu");
    await page.getByRole("button", { name: "Try again" }).click();
    await page.waitForSelector(".menu-item");
    check(`${label}: Try again recovers from a network failure`, (await page.locator(".menu-item").count()) === items.length);

    await page.route("**/api/menu", (r) => r.fulfill(json(500, { error: { status: 500, message: "Internal server error" } })));
    await page.goto(`${BASE}/menu.html`, { waitUntil: "networkidle" });
    check(`${label}: server error shows its own error state`, await page.getByRole("heading", { name: "The menu isn't available right now" }).isVisible());
    await shot(page, `menu-error-${label}`, false);
    await page.unroute("**/api/menu");
    await page.getByRole("button", { name: "Try again" }).click();
    await page.waitForSelector(".menu-item");
    check(`${label}: Try again recovers from a server error`, (await page.locator(".menu-item").count()) === items.length);

    await page.route("**/api/menu", (r) => r.fulfill(json(200, { data: [] })));
    await page.goto(`${BASE}/menu.html`, { waitUntil: "networkidle" });
    check(`${label}: an empty menu shows the empty state and no filters`,
        (await page.getByRole("heading", { name: "The menu is being written" }).isVisible()) && (await page.locator("[data-filter]").count()) === 0);
    await page.unroute("**/api/menu");

    // 11. Responsiveness after everything.
    await page.goto(`${BASE}/menu.html`, { waitUntil: "networkidle" });
    check(`${label}: still no horizontal overflow when signed in`, (await overflow(page)) === 0);

    const expectedNetworkLog = /^error: Failed to load resource: (the server responded with a status of (409|500)\b|net::ERR_INTERNET_DISCONNECTED)/;
    const unexpected = consoleText.filter((t) => t.startsWith("pageerror") || (t.startsWith("error") && !expectedNetworkLog.test(t)));
    check(`${label}: no JavaScript errors or unexpected console errors`, unexpected.length === 0, unexpected.join(" | "));
    await browser.close();
}

await run("desktop", { viewport: { width: 1280, height: 900 } });
await run("tablet", { viewport: { width: 768, height: 1024 } });
await run("mobile", { ...devices["iPhone 13"] });

const failed = results.filter((r) => !r.ok);
console.log(`\n${results.length - failed.length}/${results.length} checks passed`);
if (failed.length) {
    console.log("FAILED:\n" + failed.map((f) => `  ${f.name} ${f.detail}`).join("\n"));
    process.exit(1);
}

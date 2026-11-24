/**
 * Milestone 4: whole-site audit in real Chromium at desktop, tablet and mobile sizes, against the real backend.
 *
 *  - Navigation and authentication state across every page (header, landing, footer links; aria-current).
 *  - Accessibility rules on every page (signed out, signed in empty, signed in with orders): one h1 and no skipped
 *    heading levels, accessible names, labelled fields, unique ids, targets of at least 24×24 px (WCAG 2.2 AA),
 *    landmarks, a visible focus indicator on every Tab stop, no horizontal overflow, no JavaScript errors.
 *  - Security: protected pages, another customer's order (page and API), a real staff account (role changed in the
 *    throwaway database) on every customer page and endpoint, token hygiene, no card fields.
 *  - Failed requests never report success (menu, cart, checkout, payment retry).
 *
 *   java -jar target/musecafe-prototype-0.1.0-SNAPSHOT.jar --server.port=18080 \
 *        "--spring.datasource.url=jdbc:h2:file:$PWD/target/demo-m4/musecafe;AUTO_SERVER=TRUE"
 *   BASE_URL=http://localhost:18080 H2_JAR=~/.m2/repository/com/h2database/h2/2.2.224/h2-2.2.224.jar \
 *   DB_URL="jdbc:h2:file:$PWD/target/demo-m4/musecafe;AUTO_SERVER=TRUE" node src/test/browser/site-audit.e2e.mjs
 */
import { createRequire } from "node:module";
import { execFileSync } from "node:child_process";

const require = createRequire(import.meta.url);
const { chromium, devices } = require("playwright");

const BASE = (process.env.BASE_URL ?? "http://localhost:8080").replace(/\/$/, "");
const H2_JAR = process.env.H2_JAR ?? "";
const DB_URL = process.env.DB_URL ?? "";
if (!H2_JAR || !DB_URL) { console.error("H2_JAR and DB_URL are required (throwaway database under target/)"); process.exit(2); }
if (!DB_URL.includes("/target/") || DB_URL.includes("/data/musecafedb")) { console.error("DB_URL must be under target/, never ./data"); process.exit(2); }
const sql = (statement) => execFileSync("java", ["-cp", H2_JAR, "org.h2.tools.Shell", "-url", DB_URL, "-user", "sa", "-password", "", "-sql", statement], { stdio: "ignore" });

const results = [];
function check(name, condition, detail = "") {
    results.push({ name, ok: Boolean(condition), detail });
    console.log(`${condition ? "PASS" : "FAIL"}  ${name}${detail ? `  (${detail})` : ""}`);
}
const path = (page) => { const u = new URL(page.url()); return u.pathname + u.search; };
const json = (status, body) => ({ status, contentType: "application/json", body: JSON.stringify(body) });

/** Static accessibility and layout rules for the current page; returns a list of problems. */
function auditPage() {
    const issues = [];
    const visible = (el) => { const r = el.getBoundingClientRect(); const s = getComputedStyle(el); return r.width > 0 && r.height > 0 && s.visibility !== "hidden" && s.display !== "none"; };
    const nameOf = (el) => (el.getAttribute("aria-label") || (el.getAttribute("aria-labelledby") || "").split(" ").map((id) => document.getElementById(id)?.textContent || "").join(" ") ||
        el.textContent || el.getAttribute("title") || el.getAttribute("alt") || "").trim();
    if (document.documentElement.lang !== "en") issues.push("html lang is not en");
    const headings = [...document.querySelectorAll("h1,h2,h3,h4,h5,h6")].filter(visible).map((e) => ({ level: Number(e.tagName[1]), text: e.textContent.trim().slice(0, 40) }));
    const h1s = headings.filter((x) => x.level === 1).length;
    if (h1s !== 1) issues.push(`${h1s} h1 elements`);
    if (headings[0] && headings[0].level !== 1) issues.push(`first heading is h${headings[0].level} "${headings[0].text}"`);
    for (let i = 1; i < headings.length; i++) {
        if (headings[i].level > headings[i - 1].level + 1) issues.push(`heading skips h${headings[i - 1].level}→h${headings[i].level} at "${headings[i].text}"`);
    }
    const ids = new Map();
    document.querySelectorAll("[id]").forEach((e) => ids.set(e.id, (ids.get(e.id) ?? 0) + 1));
    for (const [id, n] of ids) if (n > 1) issues.push(`duplicate id "${id}"`);
    for (const el of document.querySelectorAll('a[href], button, input:not([type="hidden"]), select, textarea')) {
        if (!visible(el)) continue;
        if (el.matches("input, select, textarea")) {
            if (!(el.labels?.length || el.getAttribute("aria-label") || el.getAttribute("aria-labelledby"))) issues.push(`unlabelled field #${el.id}`);
            if (/^cc-/.test(el.getAttribute("autocomplete") ?? "")) issues.push(`card field #${el.id}`);
        } else if (!nameOf(el)) {
            issues.push(`no accessible name: ${el.outerHTML.slice(0, 70)}`);
        }
        const r = el.getBoundingClientRect();
        const inlineLink = el.tagName === "A" && getComputedStyle(el).display === "inline";
        if (!inlineLink && el.type !== "radio" && el.type !== "checkbox" && (r.width < 24 || r.height < 24)) issues.push(`target ${Math.round(r.width)}×${Math.round(r.height)} "${nameOf(el).slice(0, 25)}"`);
    }
    for (const img of document.querySelectorAll("img")) if (!img.hasAttribute("alt")) issues.push("img without alt");
    for (const sel of ["header", "nav", "main", "footer"]) if (!document.querySelector(sel)) issues.push(`no <${sel}>`);
    const over = document.documentElement.scrollWidth - document.documentElement.clientWidth;
    if (over > 0) issues.push(`horizontal overflow ${over}px`);
    return issues;
}

/** Tabs through the page and returns the stops without a visible focus indicator (outline or box-shadow ring). */
async function focusAudit(page) {
    const missing = [];
    const seen = new Set();
    await page.evaluate(() => document.activeElement?.blur());
    for (let i = 0; i < 80; i++) {
        await page.keyboard.press("Tab");
        const info = await page.evaluate(() => {
            const el = document.activeElement;
            if (!el || el === document.body) return null;
            const s = getComputedStyle(el);
            return {
                key: `${el.tagName}|${el.id}|${el.getAttribute("href")}|${el.textContent.trim().slice(0, 20)}`,
                ring: (s.outlineStyle !== "none" && parseFloat(s.outlineWidth) > 0) || s.boxShadow !== "none",
                text: (el.getAttribute("aria-label") || el.textContent || el.id).trim().slice(0, 30),
            };
        });
        if (!info || seen.has(info.key)) break;
        seen.add(info.key);
        if (!info.ring) missing.push(info.text);
    }
    return { stops: seen.size, missing };
}

async function registerAndLogin(page, label, tag) {
    const email = `audit-${tag}-${label}-${Date.now()}@example.com`;
    await page.goto(`${BASE}/login.html`, { waitUntil: "networkidle" });
    const accountId = await page.evaluate(async (email) => {
        const r = await fetch("/api/accounts", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ email, password: "correct horse", firstName: "Ada", lastName: "Audit" }) });
        return (await r.json()).data.id;
    }, email);
    return { email, accountId, login: async () => {
        await page.goto(`${BASE}/login.html`, { waitUntil: "networkidle" });
        await page.fill("#login-email", email);
        await page.fill("#login-password", "correct horse");
        await page.press("#login-password", "Enter");
        await page.waitForURL((u) => u.pathname !== "/login.html");
    } };
}

async function run(label, contextOptions) {
    const browser = await chromium.launch();
    const context = await browser.newContext(contextOptions);
    const page = await context.newPage();
    const consoleText = [];
    const requestUrls = [];
    page.on("console", (m) => consoleText.push(`${m.type()}: ${m.text()}`));
    page.on("pageerror", (e) => consoleText.push(`pageerror: ${e.message}`));
    page.on("request", (r) => requestUrls.push(r.url()));
    const { width, height } = contextOptions.viewport;
    console.log(`\n=== ${label} (${width}x${height}) ===`);
    const audit = async (url, tag = url) => {
        await page.goto(`${BASE}${url}`, { waitUntil: "networkidle" });
        await page.waitForTimeout(100);
        const issues = await page.evaluate(auditPage);
        const focus = await focusAudit(page);
        check(`${label}: accessibility and layout rules on ${tag}`, issues.length === 0 && focus.missing.length === 0 && focus.stops > 0,
            [...issues, ...focus.missing.map((m) => `no focus ring on "${m}"`)].join(" | ") || `${focus.stops} tab stops`);
    };
    const openNav = async () => { const t = page.locator(".nav-toggle"); if (await t.isVisible()) await t.click(); };
    const menu = (await (await fetch(`${BASE}/api/menu`)).json()).data;

    // ---------- Signed out: pages, navigation, protected pages ----------
    for (const url of ["/", "/login.html", "/login.html#register", "/menu.html", "/styleguide.html"]) await audit(url);
    await page.goto(`${BASE}/`, { waitUntil: "networkidle" });
    await openNav();
    check(`${label}: signed-out header shows Menu and Sign in only`,
        (await page.locator(".site-nav__link").allTextContents()).join() === "Menu" && (await page.locator(".site-nav__account a").textContent()) === "Sign in");
    const landingLinks = await page.locator("main a[href], footer a[href]").evaluateAll((as) => as.map((a) => a.getAttribute("href")));
    const broken = [];
    for (const href of new Set(landingLinks)) {
        const status = (await page.request.get(new URL(href, BASE).toString())).status();
        if (status !== 200) broken.push(`${href} ${status}`);
    }
    check(`${label}: every landing and footer link resolves`, broken.length === 0 && landingLinks.length >= 3, broken.join(", ") || landingLinks.join(" "));
    for (const protectedPage of ["/dashboard.html", "/cart.html", "/checkout.html", "/orders.html", "/order.html?id=00000000-0000-0000-0000-000000000000"]) {
        await page.goto(`${BASE}${protectedPage}`, { waitUntil: "networkidle" });
        check(`${label}: ${protectedPage.split("?")[0]} requires signing in (and returns there)`, path(page) === `/login.html?next=${encodeURIComponent(protectedPage)}`);
    }

    // ---------- Customer A: empty pages, then pages with data ----------
    const a = await registerAndLogin(page, label, "a");
    await a.login();
    for (const url of ["/dashboard.html", "/cart.html", "/checkout.html", "/orders.html"]) await audit(url, `${url} (empty)`);
    const orders = await page.evaluate(async (m) => {
        const { api } = await import("/js/layout.js");
        const key = () => `checkout-${crypto.randomUUID()}`;
        await api.addToCart(m[0].menuItemId, 2); const paid = await api.checkout("tok_visa", key());
        await api.addToCart(m[1].menuItemId, 1); const declined = await api.checkout("tok_decline", key());
        await api.addToCart(m[2].menuItemId, 1); const pending = await api.checkout("tok_error", key());
        await api.addToCart(m[3].menuItemId, 2); await api.addToCart(m[4].menuItemId, 1);
        return { paid: paid.orderId, declined: declined.orderId, pending: pending.orderId };
    }, menu);
    for (const url of ["/", "/dashboard.html", "/menu.html", "/cart.html", "/checkout.html", "/orders.html",
        `/order.html?id=${orders.paid}`, `/order.html?id=${orders.declined}`, `/order.html?id=${orders.pending}`, "/order.html?id=not-an-order"]) {
        await audit(url, url.replace(/[0-9a-f-]{36}/, "<id>"));
    }
    check(`${label}: a malformed order link says "Order not found" (no retry)`,
        (await page.textContent("h1")) === "Order not found" && (await page.getByRole("button", { name: "Try again" }).count()) === 0);

    // Header navigation while signed in: every link works and marks the current page.
    const current = [];
    for (const [text, url] of [["Menu", "/menu.html"], ["Dashboard", "/dashboard.html"], ["Orders", "/orders.html"], ["Cart", "/cart.html"]]) {
        await openNav();
        await page.locator(".site-nav__link", { hasText: text }).click();
        await page.waitForURL(`${BASE}${url}`);
        current.push(await page.locator('.site-nav__link[aria-current="page"]').textContent());
    }
    check(`${label}: signed-in header links all work and mark the current page`, current.join() === "Menu,Dashboard,Orders,Cart", current.join());
    await page.goto(`${BASE}/`, { waitUntil: "networkidle" });
    check(`${label}: the landing page reflects the sign-in state`, (await page.textContent("#hero-account")) === "Go to your dashboard" && (await page.getAttribute("#hero-account", "href")) === "/dashboard.html");
    await page.goto(`${BASE}/login.html`, { waitUntil: "networkidle" });
    check(`${label}: a signed-in visit to the login page goes on to the dashboard`, path(page) === "/dashboard.html");

    // ---------- Failed requests never report success ----------
    const fail = (r) => r.fulfill(json(500, { error: { status: 500, message: "Internal server error" } }));
    await page.route("**/api/cart/items", fail);
    await page.goto(`${BASE}/menu.html`, { waitUntil: "networkidle" });
    await page.locator(`[data-item-id="${menu[5].menuItemId}"] [data-add-item]`).click();
    await page.waitForSelector("#menu-cart-status .notice");
    check(`${label}: a failed add to cart is not reported as added`, !(await page.textContent("#menu-cart-status")).includes("was added") && (await page.isVisible("#menu-cart-status .notice--error")));
    await page.unroute("**/api/cart/items");
    await page.route("**/api/cart/items/**", fail);
    await page.goto(`${BASE}/cart.html`, { waitUntil: "networkidle" });
    const qtyBefore = await page.locator(".quantity__input").first().inputValue();
    await page.locator('[aria-label^="Increase quantity"]').first().click();
    await page.waitForSelector("#cart-status .notice--error");
    check(`${label}: a failed cart update leaves the quantity unchanged`, (await page.locator(".quantity__input").first().inputValue()) === qtyBefore && !(await page.textContent("#cart-status")).includes("updated"));
    await page.unroute("**/api/cart/items/**");
    await page.route("**/api/checkout", fail);
    await page.goto(`${BASE}/checkout.html`, { waitUntil: "networkidle" });
    await page.click("#place-order");
    await page.waitForSelector("#finish-checkout");
    check(`${label}: a failed checkout is not reported as placed (recovery offered instead)`, path(page) === "/checkout.html" && (await page.textContent("#checkout-status")).includes("couldn't confirm"));
    await page.unroute("**/api/checkout");
    await page.click("#finish-checkout");
    await page.waitForURL(/\/order\.html\?id=/);
    await page.route("**/api/orders/*/payment", fail);
    await page.goto(`${BASE}/order.html?id=${orders.declined}`, { waitUntil: "networkidle" });
    await page.click("#retry-payment");
    await page.waitForSelector("#order-status .notice");
    check(`${label}: a failed payment retry does not show a confirmation`, (await page.textContent("h1")) === "Your payment was declined");
    await page.unroute("**/api/orders/*/payment");

    // ---------- Another customer cannot see A's orders ----------
    const tokenA = await page.evaluate(() => JSON.parse(sessionStorage.getItem("musecafe.session")).token);
    await page.evaluate(() => sessionStorage.clear());
    const b = await registerAndLogin(page, label, "b");
    await b.login();
    await page.goto(`${BASE}/order.html?id=${orders.paid}`, { waitUntil: "networkidle" });
    check(`${label}: another customer's order page says "Order not found" and shows nothing of it`,
        (await page.textContent("h1")) === "Order not found" && (await page.locator('[data-field="order-number"]').count()) === 0);
    const foreign = await page.evaluate(async (id) => {
        const { api } = await import("/js/layout.js");
        const status = async (f) => { try { await f(); return 200; } catch (e) { return e.status; } };
        return { get: await status(() => api.order(id)), pay: await status(() => api.pay(id, "tok_visa")), list: (await api.orders()).length };
    }, orders.declined);
    check(`${label}: the API refuses another customer's order (404) and lists none of them`, foreign.get === 404 && foreign.pay === 404 && foreign.list === 0, JSON.stringify(foreign));
    await page.goto(`${BASE}/orders.html`, { waitUntil: "networkidle" });
    check(`${label}: B's order history is empty`, await page.getByRole("heading", { name: "No orders yet" }).isVisible());

    // ---------- A real staff account (role changed to BARISTA in the throwaway database) ----------
    await page.evaluate(() => sessionStorage.clear());
    const staff = await registerAndLogin(page, label, "staff");
    sql(`DELETE FROM ACCOUNT_ROLES WHERE ACCOUNT_ID = '${staff.accountId}'; INSERT INTO ACCOUNT_ROLES (ACCOUNT_ID, ROLE_NAME) VALUES ('${staff.accountId}', 'BARISTA')`);
    await staff.login();
    const staffPages = {};
    for (const [url, heading] of [["/dashboard.html", "This dashboard is for customer accounts"], ["/cart.html", "The cart is for customer accounts"],
        ["/checkout.html", "Checkout is for customer accounts"], ["/orders.html", "Order history is for customer accounts"],
        [`/order.html?id=${orders.paid}`, "This page is for customer accounts"]]) {
        await page.goto(`${BASE}${url}`, { waitUntil: "networkidle" });
        staffPages[url.split("?")[0]] = (await page.getByRole("heading", { name: heading }).isVisible()) && (await page.getByRole("button", { name: "Try again" }).count()) === 0;
    }
    check(`${label}: a staff account gets an explanation (no retry) on every customer page`, Object.values(staffPages).every(Boolean), JSON.stringify(staffPages));
    await page.goto(`${BASE}/menu.html`, { waitUntil: "networkidle" });
    await page.locator(`[data-item-id="${menu[0].menuItemId}"] [data-add-item]`).click();
    await page.waitForSelector("#menu-cart-status .notice");
    check(`${label}: a staff account can browse the menu but not add to a cart`, (await page.textContent("#menu-cart-status")).includes("Only customer accounts"));
    const staffApi = await page.evaluate(async ([itemId, orderId]) => {
        const { api } = await import("/js/layout.js");
        const status = async (f) => { try { await f(); return 200; } catch (e) { return e.status; } };
        return [await status(() => api.cart()), await status(() => api.addToCart(itemId, 1)), await status(() => api.checkout("tok_visa", `checkout-${crypto.randomUUID()}`)),
            await status(() => api.orders()), await status(() => api.order(orderId)), await status(() => api.dashboard())];
    }, [menu[0].menuItemId, orders.paid]);
    check(`${label}: every customer-only endpoint answers 403 to staff`, staffApi.every((s) => s === 403), staffApi.join(","));

    // ---------- Token hygiene and card data ----------
    check(`${label}: customer A's token never appeared in a URL or the console`, !requestUrls.some((u) => u.includes(tokenA)) && !consoleText.some((t) => t.includes(tokenA)));
    check(`${label}: nothing was stored in localStorage`, await page.evaluate(() => localStorage.length === 0));

    const expected = /^error: Failed to load resource: the server responded with a status of (401|403|404|500)\b/;
    const unexpected = consoleText.filter((t) => t.startsWith("pageerror") || (t.startsWith("error") && !expected.test(t)));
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

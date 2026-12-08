/**
 * Browser test for Milestone 3 F2: login, registration, dashboard and sign-out in real Chromium.
 *
 * Needs a running application (use a throwaway database, never ./data) and Playwright with Chromium:
 *   java -jar target/musecafe-prototype-0.1.0-SNAPSHOT.jar --server.port=18080 \
 *        --spring.datasource.url=jdbc:h2:file:./target/demo-f2/musecafe
 *   BASE_URL=http://localhost:18080 SCREENSHOT_DIR=target/demo-f2/shots node src/test/browser/auth-dashboard.e2e.mjs
 *
 * Not part of CI (CI has no browser); the logic it drives is unit-tested in src/test/js.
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
const path = (page) => { const u = new URL(page.url()); return u.pathname + u.search; };
const shot = async (page, name, fullPage = true) => { if (SHOTS) await page.screenshot({ path: `${SHOTS}/${name}.png`, fullPage }); };
const overflow = (page) => page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);

async function openMobileNavIfNeeded(page) {
    const toggle = page.locator(".nav-toggle");
    if (await toggle.isVisible()) await toggle.click();
}

async function signOut(page) {
    await openMobileNavIfNeeded(page);
    await page.getByRole("button", { name: "Sign out" }).click();
    await page.waitForURL(/\/login\.html\?signedout=1$/);
}

async function fillRegistration(page, { first = "Fran", last = "Frontend", email, phone = "", password = "correct horse", confirm = password }) {
    await page.getByRole("tab", { name: "Create account" }).click();
    await page.fill("#register-first-name", first);
    await page.fill("#register-last-name", last);
    await page.fill("#register-email", email);
    await page.fill("#register-phone", phone);
    await page.fill("#register-password", password);
    await page.fill("#register-confirm-password", confirm);
}

async function login(page, email, password) {
    await page.getByRole("tab", { name: "Sign in" }).click();
    await page.fill("#login-email", email);
    await page.fill("#login-password", password);
    await page.press("#login-password", "Enter");
}

async function run(label, contextOptions) {
    const browser = await chromium.launch();
    const context = await browser.newContext(contextOptions);
    const page = await context.newPage();
    const consoleText = [];
    page.on("console", (m) => consoleText.push(`${m.type()}: ${m.text()}`));
    page.on("pageerror", (e) => consoleText.push(`pageerror: ${e.message}`));
    const urls = [];
    page.on("request", (r) => urls.push(r.url()));
    const email = `f2-${label}-${Date.now()}@example.com`;
    const password = "correct horse";

    console.log(`\n=== ${label} (${contextOptions.viewport.width}x${contextOptions.viewport.height}) ===`);

    // 1. Protected pages: redirect, and no content before the check.
    await page.goto(`${BASE}/dashboard.html`, { waitUntil: "networkidle" });
    check(`${label}: signed-out dashboard redirects to login with next`, path(page) === "/login.html?next=%2Fdashboard.html", path(page));
    const probe = await context.newPage();
    await probe.route("**/js/pages/dashboard.js", (r) => r.abort());
    await probe.goto(`${BASE}/dashboard.html`, { waitUntil: "domcontentloaded" });
    const hidden = await probe.evaluate(() => getComputedStyle(document.querySelector("#main")).visibility);
    check(`${label}: protected content stays hidden until the session check runs`, hidden === "hidden", hidden);
    await probe.close();

    // 2. Login validation.
    await page.goto(`${BASE}/login.html`, { waitUntil: "networkidle" });
    check(`${label}: login page has no horizontal overflow`, (await overflow(page)) === 0);
    await shot(page, `login-${label}`);
    await page.getByRole("button", { name: "Sign in", exact: true }).click();
    const loginErrors = await page.locator("#login-form .field__error:not([hidden])").allTextContents();
    check(`${label}: empty sign-in shows both field errors`, loginErrors.length === 2, loginErrors.join(" | "));
    check(`${label}: first invalid field is focused and marked`, await page.evaluate(() => document.activeElement.id === "login-email" && document.activeElement.getAttribute("aria-invalid") === "true"));
    check(`${label}: error summary is announced`, (await page.locator('#login-form [role="alert"]').count()) === 1);
    await page.fill("#login-email", "not-an-email");
    check(`${label}: editing a field clears its error`, (await page.locator("#login-email").getAttribute("aria-invalid")) === null);

    // 3. Tabs by keyboard and password toggle.
    await page.focus("#tab-login");
    await page.keyboard.press("ArrowRight");
    check(`${label}: ArrowRight selects the Create account tab`,
        (await page.getAttribute("#tab-register", "aria-selected")) === "true" && (await page.isVisible("#register-form")) && !(await page.isVisible("#login-form")));
    check(`${label}: tab state is in the URL fragment only`, new URL(page.url()).hash === "#register");
    await page.fill("#register-password", "secret-pass");
    await page.click('[data-password-toggle="register-password"]');
    const toggled = [await page.getAttribute("#register-password", "type"), await page.getAttribute('[data-password-toggle="register-password"]', "aria-pressed")];
    check(`${label}: password toggle reveals the password`, toggled[0] === "text" && toggled[1] === "true", toggled.join(","));
    await page.click('[data-password-toggle="register-password"]');
    check(`${label}: password toggle hides it again`, (await page.getAttribute("#register-password", "type")) === "password");

    // 4. Registration validation.
    await fillRegistration(page, { email: "fran@", password: "short", confirm: "different" });
    await page.getByRole("button", { name: "Create account" }).click();
    const regErrors = await page.locator("#register-form .field__error:not([hidden])").allTextContents();
    check(`${label}: registration validation catches e-mail, length and mismatch`,
        regErrors.some((t) => /name@example/.test(t)) && regErrors.some((t) => /at least 8/.test(t)) && regErrors.some((t) => /match/.test(t)), regErrors.join(" | "));
    await shot(page, `register-errors-${label}`);

    // 5. Registration (automatic sign-in) → dashboard, empty states.
    await fillRegistration(page, { email, phone: "+1 305 555 0100" });
    await page.getByRole("button", { name: "Create account" }).click();
    await page.waitForURL(`${BASE}/dashboard.html`);
    await page.waitForSelector("#dashboard .dashboard__summary dd, #dashboard .dashboard__empty-cart");
    check(`${label}: registration signs in and opens the dashboard`, path(page) === "/dashboard.html");
    check(`${label}: dashboard greets the customer`, (await page.textContent("#dashboard-title")) === "Welcome back, Fran");
    check(`${label}: account card shows name and e-mail`,
        (await page.textContent('[data-field="name"]')) === "Fran Frontend" && (await page.textContent('[data-field="email"]')) === email);
    check(`${label}: empty cart state`, (await page.isVisible('[data-field="cart-empty"]')) && (await page.getByRole("link", { name: "Go to cart" }).getAttribute("href")) === "/cart.html");
    check(`${label}: no-order-history state`, await page.getByRole("heading", { name: "No orders yet" }).isVisible());
    check(`${label}: header shows greeting and Dashboard is current`,
        (await page.locator('.site-nav__link[aria-current="page"]').textContent()) === "Dashboard" && /Fran Frontend/.test(await page.locator(".site-nav__greeting").textContent()));
    await shot(page, `dashboard-empty-${label}`);

    // 6. Real orders: one paid, one declined; then two units in the cart.
    const seeded = await page.evaluate(async () => {
        const { api } = await import("/js/layout.js");
        const menu = await api.menu();
        await api.addToCart(menu[0].menuItemId, 2);
        const paid = await api.checkout("tok_visa", crypto.randomUUID());
        await api.addToCart(menu[1].menuItemId, 1);
        const declined = await api.checkout("tok_decline", crypto.randomUUID());
        const cart = await api.addToCart(menu[2].menuItemId, 2);
        return { paid: paid.status, receipt: paid.payment.receiptNumber, paidNumber: paid.orderNumber, declined: declined.status, cartCount: cart.itemCount, subtotal: cart.subtotal };
    });
    await page.reload({ waitUntil: "networkidle" });
    await page.waitForSelector(".order-list__item");
    check(`${label}: cart card shows total quantity and subtotal`,
        (await page.textContent('[data-field="item-count"]')) === `${seeded.cartCount} items` && (await page.textContent('[data-field="subtotal"]')) === `$${seeded.subtotal}`,
        `${seeded.cartCount} items, $${seeded.subtotal}`);
    check(`${label}: View cart links to the cart`, (await page.getByRole("link", { name: "View cart" }).getAttribute("href")) === "/cart.html");
    const rows = await page.locator(".order-list__item").evaluateAll((items) => items.map((li) => ({
        number: li.querySelector(".order-list__number").textContent,
        status: li.querySelector(".status").textContent,
        statusCode: li.querySelector(".status").dataset.status,
        receipt: li.querySelector('[data-field="receipt"]').textContent,
        total: li.querySelector("dd.price").textContent,
        placed: li.querySelector("time").textContent,
        link: li.querySelector("a").getAttribute("href"),
    })));
    check(`${label}: recent orders listed newest first with status`, rows.length === 2 && rows[0].statusCode === "AWAITING_PAYMENT" && rows[1].statusCode === "PAID", rows.map((r) => `${r.number} ${r.status}`).join(" / "));
    check(`${label}: paid order shows its receipt number`, rows[1].receipt === seeded.receipt && rows[1].number === seeded.paidNumber, rows[1].receipt);
    check(`${label}: unpaid order shows no receipt`, rows[0].receipt === "Not issued yet");
    check(`${label}: order rows show date, total and a link`, rows.every((r) => /\d{4}, \d{1,2}:\d{2} [ap]m$/.test(r.placed) && /^\$\d+\.\d{2}$/.test(r.total) && r.link.startsWith("/order.html?id=")));
    check(`${label}: status badges are labelled for screen readers`, await page.evaluate(() =>
        [...document.querySelectorAll(".order-list__details dt")].filter((dt) => dt.textContent === "Status").length === document.querySelectorAll(".order-list__item").length));
    check(`${label}: dashboard has no horizontal overflow`, (await overflow(page)) === 0);
    await shot(page, `dashboard-${label}`);

    // 7. API error with retry, 403, loading state (mocked responses).
    await page.route("**/api/dashboard", (r) => r.fulfill({ status: 500, contentType: "application/json", body: '{"error":{"status":500,"message":"Internal server error"}}' }));
    await page.reload({ waitUntil: "networkidle" });
    check(`${label}: API error shows an error state`, await page.getByRole("heading", { name: "We couldn't load your dashboard" }).isVisible());
    await shot(page, `dashboard-error-${label}`, false);
    await page.unroute("**/api/dashboard");
    await page.getByRole("button", { name: "Try again" }).click();
    await page.waitForSelector(".order-list__item");
    check(`${label}: Try again recovers`, (await page.locator(".order-list__item").count()) === 2);
    await page.route("**/api/dashboard", (r) => r.fulfill({ status: 403, contentType: "application/json", body: '{"error":{"status":403,"message":"Forbidden"}}' }));
    await page.reload({ waitUntil: "networkidle" });
    check(`${label}: 403 explains the dashboard is for customers`, await page.getByRole("heading", { name: "This dashboard is for customer accounts" }).isVisible());
    await page.unroute("**/api/dashboard");
    let release;
    const gate = new Promise((resolve) => { release = resolve; });
    await page.route("**/api/dashboard", async (r) => { await gate; await r.continue(); });
    await page.reload({ waitUntil: "domcontentloaded" });
    await page.waitForSelector("#dashboard .skeleton");
    check(`${label}: loading state while the dashboard loads`,
        (await page.getAttribute("#dashboard", "aria-busy")) === "true" && (await page.textContent('#dashboard [role="status"]')) === "Loading your dashboard…");
    release();
    await page.waitForSelector(".order-list__item");
    await page.unroute("**/api/dashboard");

    // 8. Sign out clears the session (locally and on the server).
    const oldToken = await page.evaluate(() => JSON.parse(sessionStorage.getItem("musecafe.session")).token);
    check(`${label}: token never appears in a URL or the console`,
        !urls.some((u) => u.includes(oldToken)) && !consoleText.some((t) => t.includes(oldToken)) && !page.url().includes(oldToken));
    await signOut(page);
    check(`${label}: sign-out shows a confirmation`, await page.getByText("You have signed out of Muse Café.").isVisible());
    check(`${label}: sign-out clears the stored session`, (await page.evaluate(() => sessionStorage.getItem("musecafe.session"))) === null);
    const status = await page.evaluate(async (token) => (await fetch("/api/me", { headers: { Authorization: `Bearer ${token}` } })).status, oldToken);
    check(`${label}: the old token is rejected by the server`, status === 401, String(status));
    await page.goto(`${BASE}/dashboard.html`, { waitUntil: "networkidle" });
    check(`${label}: after sign-out the dashboard requires login`, path(page).startsWith("/login.html?next="));

    // 9. Duplicate registration.
    await page.goto(`${BASE}/login.html#register`, { waitUntil: "networkidle" });
    await fillRegistration(page, { email: email.toUpperCase() });
    await page.getByRole("button", { name: "Create account" }).click();
    await page.waitForSelector("#register-email-error:not([hidden])");
    check(`${label}: duplicate e-mail is reported on the e-mail field`, /already exists/.test(await page.textContent("#register-email-error")) && path(page).startsWith("/login.html"));

    // 10. Failed login.
    await login(page, email, "wrong password");
    await page.waitForSelector('#login-form .notice--error');
    check(`${label}: wrong password shows a clear error`, /don't match an account/.test(await page.textContent("#login-form .notice--error")));
    check(`${label}: wrong password clears the password field`, (await page.inputValue("#login-password")) === "");
    await shot(page, `login-failed-${label}`);

    // 11. Duplicate submissions are prevented.
    let loginRequests = 0;
    await page.route("**/api/auth/login", async (r) => { loginRequests++; await new Promise((x) => setTimeout(x, 600)); await r.continue(); });
    await page.fill("#login-email", email);
    await page.fill("#login-password", password);
    const submit = page.locator("#login-form button[type=submit]");
    await submit.click();
    const busy = await submit.getAttribute("aria-busy");
    await submit.click({ force: true }).catch(() => {});
    await page.press("#login-password", "Enter").catch(() => {});
    await page.waitForURL(`${BASE}/dashboard.html`);
    check(`${label}: double submit sends one login request, with a busy button`, loginRequests === 1 && busy === "true", `${loginRequests} request(s), aria-busy=${busy}`);
    await page.unroute("**/api/auth/login");

    // 12. Already signed in → the login page forwards.
    await page.goto(`${BASE}/login.html`, { waitUntil: "networkidle" });
    check(`${label}: signed-in visitor is forwarded from the login page`, path(page) === "/dashboard.html");

    // 13. Session expiry: invalid token → login with notice → back to the page.
    await page.evaluate(() => {
        const s = JSON.parse(sessionStorage.getItem("musecafe.session"));
        s.token = "expired-or-unknown-token";
        sessionStorage.setItem("musecafe.session", JSON.stringify(s));
    });
    await page.goto(`${BASE}/dashboard.html`);
    await page.waitForURL(/expired=1/);
    check(`${label}: expired session returns to login with next and expired flags`, path(page) === "/login.html?next=%2Fdashboard.html&expired=1", path(page));
    check(`${label}: session-expired message is shown`, await page.getByText("Your session has ended").isVisible());
    check(`${label}: expired session is cleared`, (await page.evaluate(() => sessionStorage.getItem("musecafe.session"))) === null);
    await shot(page, `login-expired-${label}`);
    await login(page, email, password);
    await page.waitForURL(`${BASE}/dashboard.html`);
    check(`${label}: signing in again returns to the requested page`, path(page) === "/dashboard.html");

    // 14. Redirect to the originally requested page, and open-redirect protection.
    await signOut(page);
    await page.goto(`${BASE}/orders.html`, { waitUntil: "networkidle" });
    await login(page, email, password);
    await page.waitForURL(`${BASE}/orders.html`);
    check(`${label}: login returns to the originally requested page`, path(page) === "/orders.html");
    await signOut(page);
    for (const evil of ["https://evil.example/", "//evil.example", "/\\evil.example", "javascript:alert(1)"]) {
        await page.goto(`${BASE}/login.html?next=${encodeURIComponent(evil)}`, { waitUntil: "networkidle" });
        await login(page, email, password);
        await page.waitForURL(/\/dashboard\.html$/);
        check(`${label}: next=${evil} lands on the dashboard`, page.url() === `${BASE}/dashboard.html`);
        await signOut(page);
    }

    // Chromium logs every non-2xx response as "Failed to load resource"; the 400/401/403/500 responses above are
    // deliberate (duplicate e-mail, wrong password, expired token, mocked failures). Anything else is a real error.
    const expectedNetworkLog = /^error: Failed to load resource: the server responded with a status of (400|401|403|500)\b/;
    const unexpected = consoleText.filter((t) => t.startsWith("pageerror") || (t.startsWith("error") && !expectedNetworkLog.test(t)));
    check(`${label}: no JavaScript errors or unexpected console errors`, unexpected.length === 0, unexpected.join(" | "));
    await browser.close();
}

await run("desktop", { viewport: { width: 1280, height: 900 } });
await run("mobile", { ...devices["iPhone 13"] });

const failed = results.filter((r) => !r.ok);
console.log(`\n${results.length - failed.length}/${results.length} checks passed`);
if (failed.length) {
    console.log("FAILED:\n" + failed.map((f) => `  ${f.name} ${f.detail}`).join("\n"));
    process.exit(1);
}

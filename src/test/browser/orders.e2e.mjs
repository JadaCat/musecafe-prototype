/**
 * Browser test for Milestone 3 F6: order history, in real Chromium at desktop, tablet and mobile sizes.
 *
 * Primary checks use real orders placed through the real API (approved, declined and unknown-outcome payments).
 * page.route is used only for states customers cannot produce through the API: an order with no payment attempt,
 * a staff account (403), slow loading, and network/server failures.
 *
 *   java -jar target/musecafe-prototype-0.1.0-SNAPSHOT.jar --server.port=18080 \
 *        --spring.datasource.url=jdbc:h2:file:./target/demo-f6/musecafe
 *   BASE_URL=http://localhost:18080 SCREENSHOT_DIR=target/demo-f6/shots node src/test/browser/orders.e2e.mjs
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
const json = (status, body) => ({ status, contentType: "application/json", body: JSON.stringify(body) });
const money = (s) => `$${s}`;

/** Places a real order with the given demonstration token through the shared API client. */
const placeOrder = (page, menuItemId, quantity, token) => page.evaluate(async ([id, q, t]) => {
    const { api } = await import("/js/layout.js");
    await api.addToCart(id, q);
    return api.checkout(t, `checkout-${crypto.randomUUID()}`);
}, [menuItemId, quantity, token]);
const serverOrders = (page) => page.evaluate(async () => { const { api } = await import("/js/layout.js"); return api.orders(); });
const rowsOnPage = (page) => page.locator(".order-list--history .order-list__item").evaluateAll((lis) => lis.map((li) => ({
    id: li.dataset.orderId,
    outcome: li.dataset.outcome,
    number: li.querySelector(".order-list__number").textContent,
    placed: li.querySelector("time").textContent,
    total: li.querySelector('[data-field="total"]').textContent,
    status: li.querySelectorAll(".status")[0].textContent,
    payment: li.querySelectorAll(".status")[1].textContent,
    receipt: li.querySelector('[data-field="receipt"]').textContent,
    note: li.querySelector(".history-order__note")?.textContent ?? null,
    href: li.querySelector("a").getAttribute("href"),
    label: li.querySelector("a").getAttribute("aria-label"),
})));

async function login(page, email) {
    await page.fill("#login-email", email);
    await page.fill("#login-password", "correct horse");
    await page.press("#login-password", "Enter");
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
    const menu = (await (await fetch(`${BASE}/api/menu`)).json()).data;
    const [a, b, c] = [menu[0], menu[4] ?? menu[1], menu[8] ?? menu[2]];

    // 9. Signed-out access.
    await page.goto(`${BASE}/orders.html`, { waitUntil: "networkidle" });
    check(`${label}: order history requires signing in`, path(page) === "/login.html?next=%2Forders.html");

    // 1. No orders.
    const email = `f6-${label}-${Date.now()}@example.com`;
    await page.evaluate(async (email) => {
        await fetch("/api/accounts", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ email, password: "correct horse", firstName: "Hana", lastName: "History" }) });
    }, email);
    await login(page, email);
    await page.waitForURL(`${BASE}/orders.html`);
    await page.waitForSelector("#orders .state");
    check(`${label}: no orders: empty state encourages browsing the menu`,
        (await page.getByRole("heading", { name: "No orders yet" }).isVisible()) && (await page.getByRole("link", { name: "Browse the menu" }).getAttribute("href")) === "/menu.html");
    check(`${label}: the empty result is announced`, (await page.textContent("#orders-status")) === "You haven't placed any orders yet.");
    await shot(page, `orders-empty-${label}`, false);

    // 2. One paid order.
    const paid = await placeOrder(page, a.menuItemId, 2, "tok_visa");
    await page.reload({ waitUntil: "networkidle" });
    await page.waitForSelector(".order-list--history");
    let rows = await rowsOnPage(page);
    check(`${label}: one paid order: number, date, statuses, total and receipt from the server`,
        rows.length === 1 && rows[0].number === paid.orderNumber && rows[0].total === money(paid.total) && rows[0].status === "Paid" &&
        rows[0].payment === "Completed" && rows[0].receipt === paid.payment.receiptNumber && rows[0].note === null && /\d{4}, \d{1,2}:\d{2} [ap]m$/.test(rows[0].placed),
        JSON.stringify(rows[0]));
    check(`${label}: the count reads "1 order"`, (await page.textContent('[data-field="order-count"]')) === "1 order");

    // 3–6. Multiple orders: declined and unknown outcome as well, newest first.
    const declined = await placeOrder(page, b.menuItemId, 1, "tok_decline");
    const pending = await placeOrder(page, c.menuItemId, 3, "tok_error");
    await page.reload({ waitUntil: "networkidle" });
    await page.waitForSelector(".order-list--history");
    rows = await rowsOnPage(page);
    const server = await serverOrders(page);
    check(`${label}: multiple orders are listed in the server's newest-first order`,
        rows.map((r) => r.id).join() === server.map((o) => o.orderId).join() && rows.map((r) => r.id).join() === [pending.orderId, declined.orderId, paid.orderId].join(),
        rows.map((r) => r.number).join(" / "));
    check(`${label}: every total is the server's`, rows.every((r, i) => r.total === money(server[i].total)));
    const byId = Object.fromEntries(rows.map((r) => [r.id, r]));
    check(`${label}: declined order: awaiting payment, payment declined, retry is from the order page`,
        byId[declined.orderId].status === "Awaiting payment" && byId[declined.orderId].payment === "Declined" && /Open the order to try the payment again/.test(byId[declined.orderId].note));
    check(`${label}: pending order: shown as pending, never as failed or retryable`,
        byId[pending.orderId].status === "Payment pending" && byId[pending.orderId].payment === "Pending" && /don't pay again/.test(byId[pending.orderId].note) &&
        !/declin|fail|retry|try the payment/i.test(byId[pending.orderId].note));
    check(`${label}: receipt numbers only where the server issued one`,
        byId[paid.orderId].receipt === paid.payment.receiptNumber && byId[declined.orderId].receipt === "Not issued" && byId[pending.orderId].receipt === "Not issued");
    check(`${label}: each order links to the existing order page with an accessible name`,
        rows.every((r) => r.href === `/order.html?id=${r.id}` && r.label === `View order ${r.number}`));
    check(`${label}: orders are grouped under headings`, (await page.locator(".order-list--history article h3").count()) === 3 && (await page.getByRole("heading", { name: "Your orders" }).isVisible()));
    check(`${label}: results are announced`, (await page.textContent("#orders-status")) === "Showing 3 orders, newest first.");
    check(`${label}: no horizontal overflow`, (await overflow(page)) === 0);
    check(`${label}: nothing in localStorage, no customer id in the URL`, await page.evaluate(() => localStorage.length === 0) && path(page) === "/orders.html");
    await shot(page, `orders-${label}`);

    // An order with no payment attempt (not producible through the API): injected into the real response.
    await page.route("**/api/orders", async (r) => {
        const live = await (await r.fetch()).json();
        live.data.unshift({ ...live.data[0], orderId: "unpaid-1", orderNumber: "MC-ORD-UNPAID-0001", status: "AWAITING_PAYMENT", paidAt: null, payment: null, canRetryPayment: true });
        return r.fulfill(json(200, live));
    });
    await page.reload({ waitUntil: "networkidle" });
    await page.waitForSelector('[data-order-id="unpaid-1"]');
    const unpaid = (await rowsOnPage(page))[0];
    check(`${label}: awaiting payment with no attempt (mocked): "No payment yet" and pay from the order page`,
        unpaid.status === "Awaiting payment" && unpaid.payment === "No payment yet" && /Open the order to pay/.test(unpaid.note) && unpaid.receipt === "Not issued");
    await page.unroute("**/api/orders");

    // 8. Navigation by keyboard to an individual order (the existing page).
    await page.reload({ waitUntil: "networkidle" });
    const link = page.getByRole("link", { name: `View order ${declined.orderNumber}` });
    await link.focus();
    const ring = await link.evaluate((el) => getComputedStyle(el).boxShadow);
    await page.keyboard.press("Enter");
    await page.waitForURL(`${BASE}/order.html?id=${declined.orderId}`);
    await page.waitForSelector(".order__outcome");
    check(`${label}: View order (keyboard) opens the existing order page`, (await page.textContent("h1")) === "Your payment was declined" && (await page.isVisible("#retry-payment")));
    check(`${label}: the order link has a visible focus ring`, ring && ring !== "none", ring.slice(0, 40));
    await page.goBack({ waitUntil: "networkidle" });
    await page.getByRole("link", { name: `View order ${pending.orderNumber}` }).click();
    await page.waitForSelector(".order__outcome");
    check(`${label}: the pending order opens with its explanation and no retry`, (await page.textContent("h1")) === "We're waiting to hear about your payment" && (await page.locator("#retry-payment").count()) === 0);

    // Dashboard → View all orders.
    await page.goto(`${BASE}/dashboard.html`, { waitUntil: "networkidle" });
    await page.getByRole("link", { name: "View all orders" }).click();
    await page.waitForURL(`${BASE}/orders.html`);
    check(`${label}: the dashboard's View all orders opens the history`, path(page) === "/orders.html");

    // 11–12. Network and server errors, retry; loading state.
    let release;
    const gate = new Promise((resolve) => { release = resolve; });
    await page.route("**/api/orders", async (r) => { await gate; await r.continue(); });
    await page.goto(`${BASE}/orders.html`, { waitUntil: "domcontentloaded" });
    await page.waitForSelector("#orders .spinner");
    check(`${label}: loading state, announced`, (await page.getAttribute("#orders", "aria-busy")) === "true" && (await page.textContent("#orders-status")) === "Loading your orders…");
    release();
    await page.waitForSelector(".order-list--history");
    await page.unroute("**/api/orders");
    await page.route("**/api/orders", (r) => r.abort("internetdisconnected"));
    await page.reload({ waitUntil: "networkidle" });
    check(`${label}: network failure shows the offline state, announced`,
        (await page.getByRole("heading", { name: "We couldn't reach Muse Café" }).isVisible()) && (await page.textContent("#orders-status")) === "Your orders couldn't be loaded.");
    await page.unroute("**/api/orders");
    await page.getByRole("button", { name: "Try again" }).click();
    await page.waitForSelector(".order-list--history");
    check(`${label}: Try again recovers after a network failure`, (await rowsOnPage(page)).length === 3);
    await page.route("**/api/orders", (r) => r.fulfill(json(500, { error: { status: 500, message: "Internal server error" } })));
    await page.reload({ waitUntil: "networkidle" });
    check(`${label}: server failure shows its error state`, await page.getByRole("heading", { name: "We couldn't load your orders" }).isVisible());
    await shot(page, `orders-error-${label}`, false);
    await page.unroute("**/api/orders");
    await page.getByRole("button", { name: "Try again" }).click();
    await page.waitForSelector(".order-list--history");
    check(`${label}: Try again recovers after a server failure`, (await rowsOnPage(page)).length === 3);

    // 13. Staff account (403, mocked: staff accounts are created by an administrator, not through the website).
    await page.route("**/api/orders", (r) => r.fulfill(json(403, { error: { status: 403, message: "Requires one of the roles [CUSTOMER]" } })));
    await page.reload({ waitUntil: "networkidle" });
    check(`${label}: a staff account gets an explanation, no retry`,
        (await page.getByRole("heading", { name: "Order history is for customer accounts" }).isVisible()) && (await page.getByRole("button", { name: "Try again" }).count()) === 0);
    await page.unroute("**/api/orders");

    // 10. Session expiry.
    await page.evaluate(() => { const s = JSON.parse(sessionStorage.getItem("musecafe.session")); s.token = "expired-token"; sessionStorage.setItem("musecafe.session", JSON.stringify(s)); });
    await page.reload();
    await page.waitForURL(/\/login\.html/);
    check(`${label}: an expired session returns to login, then back to the history`, path(page) === "/login.html?next=%2Forders.html&expired=1" && (await page.evaluate(() => sessionStorage.getItem("musecafe.session"))) === null);
    await login(page, email);
    await page.waitForURL(`${BASE}/orders.html`);
    await page.waitForSelector(".order-list--history");
    check(`${label}: after signing in again the history is shown`, (await rowsOnPage(page)).length === 3);

    // 15. No JavaScript errors.
    const expected = /^error: Failed to load resource: (the server responded with a status of (401|403|500)\b|net::ERR_INTERNET_DISCONNECTED)/;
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

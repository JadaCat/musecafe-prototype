/**
 * Browser test for Milestone 3 F5: checkout, simulated payment outcomes, recovery and order confirmation, in real
 * Chromium at desktop, tablet and mobile sizes, against the real backend.
 *
 * Interruptions are real: the request reaches the server (route.fetch) and the browser then loses the answer
 * (route.abort) or the page is refreshed, so recovery is checked against a genuinely placed order. Unavailable items
 * are made by marking a menu item unavailable in the throwaway H2 database (refuses anything outside target/).
 *
 *   java -jar target/musecafe-prototype-0.1.0-SNAPSHOT.jar --server.port=18080 \
 *        "--spring.datasource.url=jdbc:h2:file:$PWD/target/demo-f5/musecafe;AUTO_SERVER=TRUE"
 *   BASE_URL=http://localhost:18080 SCREENSHOT_DIR=target/demo-f5/shots \
 *   H2_JAR=~/.m2/repository/com/h2database/h2/2.2.224/h2-2.2.224.jar \
 *   DB_URL="jdbc:h2:file:$PWD/target/demo-f5/musecafe;AUTO_SERVER=TRUE" node src/test/browser/checkout.e2e.mjs
 */
import { createRequire } from "node:module";
import { execFileSync } from "node:child_process";
import { mkdirSync } from "node:fs";

const require = createRequire(import.meta.url);
const { chromium, devices } = require("playwright");

const BASE = (process.env.BASE_URL ?? "http://localhost:8080").replace(/\/$/, "");
const SHOTS = process.env.SCREENSHOT_DIR ?? "";
const H2_JAR = process.env.H2_JAR ?? "";
const DB_URL = process.env.DB_URL ?? "";
if (SHOTS) mkdirSync(SHOTS, { recursive: true });
if (!H2_JAR || !DB_URL) { console.error("H2_JAR and DB_URL are required (throwaway database under target/)"); process.exit(2); }
if (!DB_URL.includes("/target/") || DB_URL.includes("/data/musecafedb")) { console.error("DB_URL must be under target/, never ./data"); process.exit(2); }
const setAvailable = (name, available) => execFileSync("java", ["-cp", H2_JAR, "org.h2.tools.Shell", "-url", DB_URL, "-user", "sa", "-password", "",
    "-sql", `UPDATE MENU_ITEMS SET AVAILABLE = ${available ? "TRUE" : "FALSE"} WHERE NAME = '${name.replace(/'/g, "''")}'`], { stdio: "ignore" });

const results = [];
function check(name, condition, detail = "") {
    results.push({ name, ok: Boolean(condition), detail });
    console.log(`${condition ? "PASS" : "FAIL"}  ${name}${detail ? `  (${detail})` : ""}`);
}
const path = (page) => { const u = new URL(page.url()); return u.pathname + u.search; };
const shot = async (page, name, fullPage = true) => { if (SHOTS) await page.screenshot({ path: `${SHOTS}/${name}.png`, fullPage }); };
const overflow = (page) => page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
const money = (s) => `$${s}`;
const viaApi = (page, fn, arg) => page.evaluate(async ([source, arg]) => {
    const { api } = await import("/js/layout.js");
    return new Function("api", "arg", `return (${source})(api, arg);`)(api, arg);
}, [fn.toString(), arg]);
const orders = (page) => viaApi(page, (api) => api.orders());
const addItem = (page, id, qty = 1) => viaApi(page, (api, a) => api.addToCart(a.id, a.qty), { id, qty });
// The e-mail of the account each page signed up with (for signing in again).
const CURRENT_EMAIL = new Map();
const attemptStored = (page) => page.evaluate(() => sessionStorage.getItem("musecafe.checkout-attempt"));

async function signUpAndLogin(page, label, next = "/checkout.html") {
    const email = `f5-${label}-${Date.now()}-${Math.random().toString(16).slice(2, 6)}@example.com`;
    await page.goto(`${BASE}/login.html?next=${encodeURIComponent(next)}`, { waitUntil: "networkidle" });
    await page.evaluate(async (email) => {
        await fetch("/api/accounts", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ email, password: "correct horse", firstName: "Otto", lastName: "Order" }) });
    }, email);
    await login(page, email);
    await page.waitForURL((u) => u.pathname === next.split("?")[0]);
    CURRENT_EMAIL.set(page, email);
    return email;
}
async function login(page, email) {
    await page.fill("#login-email", email);
    await page.fill("#login-password", "correct horse");
    await page.press("#login-password", "Enter");
}
async function openCheckout(page) {
    await page.goto(`${BASE}/checkout.html`, { waitUntil: "networkidle" });
    await page.waitForSelector("#place-order, #finish-checkout, #checkout .state");
}
async function placeOrder(page, token) {
    await page.check(`#payment-${token}`);
    await page.click("#place-order");
    await page.waitForURL(/\/order\.html\?id=/);
    await page.waitForSelector(".order__outcome");
    return new URL(page.url()).searchParams.get("id");
}

async function run(label, contextOptions) {
    const browser = await chromium.launch();
    const context = await browser.newContext(contextOptions);
    const page = await context.newPage();
    const consoleText = [];
    page.on("console", (m) => consoleText.push(`${m.type()}: ${m.text()}`));
    page.on("pageerror", (e) => consoleText.push(`pageerror: ${e.message}`));
    let checkoutCalls = [];
    let paymentCalls = [];
    page.on("request", (r) => {
        const p = new URL(r.url()).pathname;
        if (r.method() === "POST" && p === "/api/checkout") checkoutCalls.push({ key: r.headers()["idempotency-key"], body: r.postData() });
        if (r.method() === "POST" && /^\/api\/orders\/[^/]+\/payment$/.test(p)) paymentCalls.push(p);
    });
    const { width, height } = contextOptions.viewport;
    console.log(`\n=== ${label} (${width}x${height}) ===`);

    const menu = (await (await fetch(`${BASE}/api/menu`)).json()).data;
    const item = (name) => menu.find((i) => i.name === name) ?? menu[0];
    const cap = item("Cappuccino"), cro = item("Butter Croissant"), coldBrew = item("Cold Brew"), espresso = item("Espresso");

    // A. Signed out.
    await page.goto(`${BASE}/checkout.html`, { waitUntil: "networkidle" });
    check(`${label}: checkout requires signing in`, path(page) === "/login.html?next=%2Fcheckout.html");

    // B. Empty cart.
    await signUpAndLogin(page, label);
    await page.waitForSelector("#checkout .state");
    check(`${label}: empty cart: checkout explains and offers the way back`,
        (await page.getByRole("heading", { name: "There's nothing to check out" }).isVisible()) && (await page.locator("#place-order").count()) === 0 &&
        (await page.getByRole("link", { name: "Back to your cart" }).getAttribute("href")) === "/cart.html");

    // C. Menu → Cart → Checkout → Confirmation (approved payment).
    await page.goto(`${BASE}/menu.html`, { waitUntil: "networkidle" });
    for (const it of [cap, cro]) {
        await page.locator(`[data-item-id="${it.menuItemId}"] [data-add-item]`).click();
        await page.waitForFunction((n) => document.querySelector("#menu-cart-status")?.textContent.includes(`${n} was added`), it.name);
    }
    await page.getByRole("link", { name: "View cart" }).click();
    await page.waitForSelector(".cart-line");
    await page.getByRole("button", { name: `Increase quantity of ${cap.name}` }).click();
    await page.waitForFunction(() => document.querySelector(".quantity__input")?.value === "2");
    await page.click("#checkout-button");
    await page.waitForURL(`${BASE}/checkout.html`);
    await page.waitForSelector("#place-order");
    const cart = await viaApi(page, (api) => api.cart());
    const rows = await page.locator(".checkout-summary tbody tr").evaluateAll((trs) => trs.map((tr) => [...tr.children].map((c) => c.textContent)));
    check(`${label}: checkout lists items, quantities, unit prices and line totals from the server`,
        JSON.stringify(rows) === JSON.stringify(cart.items.map((i) => [i.name, String(i.quantity), money(i.unitPrice), money(i.lineTotal)])), JSON.stringify(rows));
    check(`${label}: subtotal and total are the server's`,
        (await page.textContent('[data-field="subtotal"]')) === money(cart.subtotal) && (await page.textContent('[data-field="total"]')) === money(cart.subtotal));
    const options = await page.locator(".payment__option").evaluateAll((ls) => ls.map((l) => l.querySelector("input").value + ":" + l.querySelector(".payment__label").textContent));
    check(`${label}: demonstration payment selector with the three labelled tokens`,
        options.join("|") === "tok_visa:Approved payment|tok_decline:Declined payment|tok_error:Unknown payment outcome" && (await page.isChecked("#payment-tok_visa")));
    check(`${label}: payments are explained as simulated, with no card field`,
        (await page.textContent(".payment__note")).includes("No card details are needed and no real money is charged") && (await page.locator('input[type="text"], input[autocomplete^="cc-"]').count()) === 0);
    check(`${label}: checkout links back to the cart`, (await page.getByRole("link", { name: "Back to cart" }).getAttribute("href")) === "/cart.html");
    check(`${label}: checkout has no horizontal overflow`, (await overflow(page)) === 0);
    await shot(page, `checkout-${label}`);
    checkoutCalls = [];
    const paidId = await placeOrder(page, "tok_visa");
    const paid = await viaApi(page, (api, id) => api.order(id), paidId);
    check(`${label}: approved payment opens the confirmation`, paid.status === "PAID" && path(page) === `/order.html?id=${paidId}&placed=1`);
    check(`${label}: one checkout request with a valid Idempotency-Key and the exact body`,
        checkoutCalls.length === 1 && /^checkout-[0-9a-f-]{36}$/.test(checkoutCalls[0].key) && checkoutCalls[0].body === '{"cardToken":"tok_visa"}', JSON.stringify(checkoutCalls));
    check(`${label}: confirmation shows heading, order number, status and receipt`,
        (await page.textContent("h1")) === "Thank you, your order is confirmed" && (await page.textContent('[data-field="order-number"]')) === paid.orderNumber &&
        (await page.textContent(".order-details .status")) === "Paid" && (await page.textContent('[data-field="receipt"]')) === paid.payment.receiptNumber);
    const orderRows = await page.locator(".order__main tbody tr").evaluateAll((trs) => trs.map((tr) => [...tr.children].map((c) => c.textContent)));
    check(`${label}: confirmation lists items with historical prices and the server total`,
        JSON.stringify(orderRows) === JSON.stringify(paid.items.map((i) => [i.name, String(i.quantity), money(i.unitPrice), money(i.lineTotal)])) && (await page.textContent('[data-field="total"]')) === money(paid.total));
    check(`${label}: the outcome is announced in a live region`, (await page.textContent("#order-status")).includes("Your payment was received") && (await page.getAttribute("#order-status", "aria-live")) === "polite");
    check(`${label}: the attempt is cleared once the order is known`, (await attemptStored(page)) === null);
    check(`${label}: the cart is empty after checkout`, (await viaApi(page, (api) => api.cart())).items.length === 0);
    check(`${label}: confirmation has no horizontal overflow`, (await overflow(page)) === 0);
    await shot(page, `order-paid-${label}`);

    // D. Duplicate-click protection.
    await addItem(page, espresso.menuItemId);
    await openCheckout(page);
    checkoutCalls = [];
    await page.route("**/api/checkout", async (r) => { await new Promise((x) => setTimeout(x, 800)); await r.continue(); });
    await page.click("#place-order");
    const busy = await page.getAttribute("#place-order", "aria-busy");
    await page.click("#place-order", { force: true, timeout: 300 }).catch(() => {});
    await page.keyboard.press("Enter").catch(() => {});
    await page.waitForURL(/\/order\.html\?id=/);
    check(`${label}: repeated clicks place one order with one request`, checkoutCalls.length === 1 && busy === "true", `${checkoutCalls.length} request(s)`);
    await page.unroute("**/api/checkout");

    // E. Declined payment, then explicit retry on the same order.
    await addItem(page, cap.menuItemId);
    await openCheckout(page);
    const before = (await orders(page)).length;
    checkoutCalls = []; paymentCalls = [];
    const declinedId = await placeOrder(page, "tok_decline");
    check(`${label}: a declined payment (HTTP 200) shows the declined order with a retry`,
        (await page.textContent("h1")) === "Your payment was declined" && (await page.isVisible("#retry-payment")) &&
        (await page.textContent(".order-details")).includes("Declined (simulated)"));
    check(`${label}: the declined order is kept; no receipt yet`, (await page.textContent('[data-field="receipt"]')).includes("Issued once the order is paid"));
    await shot(page, `order-declined-${label}`);
    await page.check("#retry-payment-tok_visa");
    await page.click("#retry-payment");
    await page.waitForFunction(() => document.querySelector("h1")?.textContent === "Thank you, your order is confirmed");
    const afterRetry = await orders(page);
    check(`${label}: retry pays the same order via the payment endpoint, no new order`,
        paymentCalls.length === 1 && paymentCalls[0] === `/api/orders/${declinedId}/payment` && checkoutCalls.length === 1 && afterRetry.length === before + 1 &&
        afterRetry.find((o) => o.orderId === declinedId).status === "PAID", `orders ${before}→${afterRetry.length}, payments ${paymentCalls.length}`);
    check(`${label}: the retry result is announced`, (await page.textContent("#order-status")).includes("Your payment was received"));

    // F. Unknown outcome: pending, no automatic or offered retry, read-only status check.
    await addItem(page, cro.menuItemId);
    await openCheckout(page);
    paymentCalls = [];
    const pendingId = await placeOrder(page, "tok_error");
    check(`${label}: unknown outcome shows the pending explanation, mentioning staff resolution`,
        (await page.textContent("h1")) === "We're waiting to hear about your payment" && (await page.textContent(".order__outcome")).includes("staff") && (await page.textContent(".order-details .status")) === "Payment pending");
    check(`${label}: no payment retry is offered for a pending payment`, (await page.locator("#retry-payment").count()) === 0);
    await shot(page, `order-pending-${label}`);
    let posts = 0;
    const countPosts = (r) => { if (r.method() === "POST") posts++; };
    page.on("request", countPosts);
    await page.click("#check-status");
    await page.waitForFunction(() => document.querySelector("#order-status")?.textContent.includes("latest status"));
    page.off("request", countPosts);
    check(`${label}: "Check status again" only reads the order`, posts === 0 && paymentCalls.length === 0 && (await viaApi(page, (api, id) => api.order(id), pendingId)).status === "PAYMENT_PENDING");

    // G. Network interruption after the server placed the order → recovery with the same key.
    await addItem(page, espresso.menuItemId);
    await openCheckout(page);
    const countG = (await orders(page)).length;
    checkoutCalls = [];
    await page.route("**/api/checkout", async (r) => { await r.fetch(); await r.abort("connectionreset"); });
    await page.click("#place-order");
    await page.waitForSelector("#finish-checkout");
    await page.unroute("**/api/checkout");
    check(`${label}: a lost answer is not treated as a failure: recovery is offered`,
        (await page.textContent("#checkout-status")).includes("couldn't confirm your order") && (await page.getByRole("heading", { name: "Your last checkout didn't finish" }).isVisible()));
    check(`${label}: the server did place the order (the browser just lost the answer)`, (await orders(page)).length === countG + 1);
    await shot(page, `checkout-recovery-${label}`);
    await page.click("#finish-checkout");
    await page.waitForURL(/\/order\.html\?id=/);
    const recoveredOrders = await orders(page);
    check(`${label}: finishing reuses the same Idempotency-Key and returns the same order (no duplicate)`,
        checkoutCalls.length === 2 && checkoutCalls[0].key === checkoutCalls[1].key && recoveredOrders.length === countG + 1 &&
        new URL(page.url()).searchParams.get("id") === recoveredOrders[0].orderId && (await attemptStored(page)) === null, `${checkoutCalls.map((c) => c.key.slice(0, 18)).join(" / ")}`);

    // H. Refresh while the checkout request is running (the server receives it).
    await addItem(page, cro.menuItemId);
    await openCheckout(page);
    const countH = (await orders(page)).length;
    checkoutCalls = [];
    let reachedServer, releaseHeld;
    const reached = new Promise((resolve) => { reachedServer = resolve; });
    const held = new Promise((resolve) => { releaseHeld = resolve; });
    // The request reaches the server; its answer is held back until after the refresh, then dropped.
    await page.route("**/api/checkout", async (r) => {
        try { await r.fetch(); } catch { /* page navigated */ }
        reachedServer();
        await held;
        try { await r.abort(); } catch { /* the page that sent it is gone */ }
    });
    await page.click("#place-order");
    await reached;
    const keyBefore = JSON.parse(await attemptStored(page)).key;
    // Refresh while the answer is still outstanding (unrouting first would resend the held request instead).
    await page.reload({ waitUntil: "networkidle" });
    releaseHeld();
    await page.waitForTimeout(200);
    await page.unroute("**/api/checkout");
    await page.waitForSelector("#finish-checkout");
    check(`${label}: after a refresh mid-checkout the same attempt is offered`, JSON.parse(await attemptStored(page)).key === keyBefore);
    await page.click("#finish-checkout");
    await page.waitForURL(/\/order\.html\?id=/);
    check(`${label}: refresh recovery creates exactly one order`, (await orders(page)).length === countH + 1 && checkoutCalls.length === 2 && checkoutCalls[1].key === keyBefore);

    // I. Session expiry during checkout.
    await addItem(page, cap.menuItemId);
    await openCheckout(page);
    const countI = (await orders(page)).length;
    await page.evaluate(() => { const s = JSON.parse(sessionStorage.getItem("musecafe.session")); s.token = "expired-token"; sessionStorage.setItem("musecafe.session", JSON.stringify(s)); });
    await page.click("#place-order");
    await page.waitForURL(/\/login\.html/);
    check(`${label}: an expired session goes to login, returning to checkout`, path(page) === "/login.html?next=%2Fcheckout.html&expired=1" && (await attemptStored(page)) !== null);
    await login(page, CURRENT_EMAIL.get(page));
    await page.waitForURL(`${BASE}/checkout.html`);
    await page.waitForSelector("#finish-checkout");
    await page.click("#finish-checkout");
    await page.waitForURL(/\/order\.html\?id=/);
    check(`${label}: after signing in again the checkout finishes once`, (await orders(page)).length === countI + 1 && (await page.textContent("h1")) === "Thank you, your order is confirmed");

    // J. Unavailable cart (real backend), and K. an item becoming unavailable while on the checkout page.
    await addItem(page, coldBrew.menuItemId);
    await addItem(page, espresso.menuItemId);
    setAvailable(coldBrew.name, false);
    try {
        await openCheckout(page);
        check(`${label}: a cart with unavailable items cannot be checked out (and says why)`,
            (await page.getByRole("heading", { name: "Some items can't be ordered" }).isVisible()) && (await page.textContent("#checkout .state")).includes(coldBrew.name) && (await page.locator("#place-order").count()) === 0);
        await shot(page, `checkout-blocked-${label}`, false);
    } finally {
        setAvailable(coldBrew.name, true);
    }
    await openCheckout(page);
    const countK = (await orders(page)).length;
    setAvailable(coldBrew.name, false);
    try {
        await page.click("#place-order");
        await page.waitForSelector("#checkout .state");
        check(`${label}: the server's final check wins: refused, explained, no order`,
            (await page.textContent("#checkout-status")).includes("no longer available") && (await orders(page)).length === countK && (await attemptStored(page)) === null);
    } finally {
        setAvailable(coldBrew.name, true);
    }
    await viaApi(page, (api) => api.clearCart());

    // L. Direct navigation to a confirmation: after login, and never another customer's order.
    const other = await browser.newContext(contextOptions);
    const otherPage = await other.newPage();
    await otherPage.goto(`${BASE}/order.html?id=${paidId}`, { waitUntil: "networkidle" });
    check(`${label}: a signed-out visit to an order goes to login first`, path(otherPage) === `/login.html?next=${encodeURIComponent(`/order.html?id=${paidId}`)}`);
    await login(otherPage, CURRENT_EMAIL.get(page));
    await otherPage.waitForURL(/\/order\.html\?id=/);
    await otherPage.waitForSelector(".order__outcome");
    check(`${label}: after login the customer sees that order`, (await otherPage.textContent('[data-field="order-number"]')) === paid.orderNumber);
    await otherPage.evaluate(() => sessionStorage.clear());
    const strangerPage = otherPage;
    await signUpAndLogin(strangerPage, `${label}-stranger`, `/order.html?id=${paidId}`);
    await strangerPage.waitForSelector("#order .state");
    check(`${label}: another customer's order is not shown`, (await strangerPage.textContent("h1")) === "Order not found" && !(await strangerPage.textContent("main")).includes(paid.orderNumber));
    await strangerPage.goto(`${BASE}/order.html?id=not a real id`, { waitUntil: "networkidle" });
    check(`${label}: a malformed order link is handled`, (await strangerPage.textContent("h1")) === "Order not found");
    await other.close();

    // M. Lost answer during a payment retry: reconcile, never assume.
    await addItem(page, espresso.menuItemId);
    await openCheckout(page);
    const retryId = await placeOrder(page, "tok_decline");
    await page.route("**/api/orders/*/payment", async (r) => { await r.fetch(); await r.abort("connectionreset"); });
    await page.check("#retry-payment-tok_visa");
    await page.click("#retry-payment");
    await page.waitForFunction(() => document.querySelector("#order-status")?.textContent.includes("Order refreshed"));
    await page.unroute("**/api/orders/*/payment");
    check(`${label}: a lost retry answer reloads the order and shows the real result (paid)`,
        (await page.textContent("h1")) === "Thank you, your order is confirmed" && (await viaApi(page, (api, id) => api.order(id), retryId)).status === "PAID");

    // N. Keyboard: the payment choice and Place order work without a mouse.
    await addItem(page, cap.menuItemId);
    await openCheckout(page);
    await page.focus("#payment-tok_visa");
    await page.keyboard.press("ArrowDown");
    const keyboardChoice = await page.evaluate(() => document.querySelector('input[name="payment"]:checked').value);
    const ring = await page.evaluate(() => getComputedStyle(document.activeElement.closest(".payment__option")).boxShadow);
    await page.keyboard.press("ArrowUp");
    await page.focus("#place-order");
    await page.keyboard.press("Enter");
    await page.waitForURL(/\/order\.html\?id=/);
    check(`${label}: arrow keys change the payment choice with a visible focus ring; Enter places the order`,
        keyboardChoice === "tok_decline" && ring !== "none" && (await page.textContent("h1")) === "Thank you, your order is confirmed");
    check(`${label}: order page has no horizontal overflow`, (await overflow(page)) === 0);

    const expected = /^error: Failed to load resource: (the server responded with a status of (401|404|409)\b|net::ERR_(CONNECTION_RESET|FAILED|ABORTED))/;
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

/**
 * Milestone 4: the complete customer journey through the real website and backend, at desktop, tablet and mobile
 * sizes, with every figure cross-checked between pages and against the API.
 *
 *  1 open the site · 2 register · 3 sign in · 4 dashboard · 5 browse and filter the menu · 6 add several items ·
 *  7 change quantities · 8 review the cart total · 9 checkout · 10 approved payment · 11 confirmation and receipt ·
 *  12 order history · 13 reopen the order · 14 dashboard shows it · 15 sign out · 16 sign in again, order still there
 *
 * Everything goes through the UI; the API is only read to compare. Needs a running application on a throwaway
 * database (never ./data) and Playwright with Chromium:
 *   java -jar target/musecafe-prototype-0.1.0-SNAPSHOT.jar --server.port=18080 \
 *        --spring.datasource.url=jdbc:h2:file:./target/demo-m4/musecafe
 *   BASE_URL=http://localhost:18080 SCREENSHOT_DIR=target/demo-m4/shots node src/test/browser/journey.e2e.mjs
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
const shot = async (page, name) => { if (SHOTS) await page.screenshot({ path: `${SHOTS}/${name}.png`, fullPage: true }); };
const overflow = (page) => page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
const money = (s) => `$${s}`;
const cents = (s) => Math.round(Number(s.replace(/[$,]/g, "")) * 100); // test-side cross-check only
const readApi = (page, fn, arg) => page.evaluate(async ([src, a]) => {
    const { api } = await import("/js/layout.js");
    return new Function("api", "a", `return (${src})(api, a);`)(api, a);
}, [fn.toString(), arg]);
const tableRows = (page, scope) => page.locator(`${scope} tbody tr`).evaluateAll((trs) => trs.map((tr) => [...tr.children].map((c) => c.textContent)));

async function navTo(page, label) {
    const toggle = page.locator(".nav-toggle");
    if (await toggle.isVisible()) await toggle.click();
    await page.locator(".site-nav__link", { hasText: label }).click();
}
async function signOut(page) {
    const toggle = page.locator(".nav-toggle");
    if (await toggle.isVisible()) await toggle.click();
    await page.getByRole("button", { name: "Sign out" }).click();
    await page.waitForURL(/\/login\.html\?signedout=1$/);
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
    const email = `journey-${label}-${Date.now()}@example.com`;
    const password = "correct horse battery";
    const overflowSeen = [];
    const noteOverflow = async () => { const o = await overflow(page); if (o > 0) overflowSeen.push(`${path(page)} ${o}px`); };

    // 1. Open the website.
    await page.goto(`${BASE}/`, { waitUntil: "networkidle" });
    check(`${label} 1: the website opens with the Muse Café landing page`, (await page.title()).startsWith("Muse Café") && (await page.locator("#menu-preview .menu-preview__item").count()) === 3);
    await noteOverflow();

    // 2. Register (through the landing page's account button).
    await page.click("#hero-account");
    await page.waitForURL(/\/login\.html/);
    await page.getByRole("tab", { name: "Create account" }).click();
    await page.fill("#register-first-name", "Jamie");
    await page.fill("#register-last-name", "Journey");
    await page.fill("#register-email", email);
    await page.fill("#register-password", password);
    await page.fill("#register-confirm-password", password);
    await page.getByRole("button", { name: "Create account" }).click();
    await page.waitForURL(`${BASE}/dashboard.html`);
    check(`${label} 2: registration creates the account and signs in`, (await page.textContent(".site-nav__greeting")) === "Hello, Jamie Journey");

    // 3. Sign in (explicitly: sign out, then use the sign-in form).
    await signOut(page);
    await page.fill("#login-email", email);
    await page.fill("#login-password", password);
    await page.press("#login-password", "Enter");
    await page.waitForURL(`${BASE}/dashboard.html`);
    check(`${label} 3: signing in with the new account works`, path(page) === "/dashboard.html");

    // 4. Dashboard.
    await page.waitForSelector('[data-field="cart-empty"]');
    check(`${label} 4: dashboard greets the customer, empty cart, no orders`,
        (await page.textContent("#dashboard-title")) === "Welcome back, Jamie" && (await page.textContent('[data-field="email"]')) === email &&
        (await page.getByRole("heading", { name: "No orders yet" }).isVisible()));
    await noteOverflow();

    // 5. Browse and filter the menu.
    await navTo(page, "Menu");
    await page.waitForURL(`${BASE}/menu.html`);
    await page.waitForSelector(".menu-item");
    const menu = (await (await fetch(`${BASE}/api/menu`)).json()).data;
    const categories = [...new Set(menu.map((i) => i.categoryName))];
    const bakery = categories.find((c) => /bakery/i.test(c)) ?? categories[1];
    await page.locator("[data-filter]", { hasText: bakery }).click();
    const filtered = await page.locator(".menu__category h2").allTextContents();
    check(`${label} 5: the menu filters to one category`, filtered.join() === bakery && path(page).startsWith("/menu.html?category="));
    await noteOverflow();

    // 6. Add several items (from two categories).
    const pastry = menu.find((i) => i.categoryName === bakery);
    await page.locator(`[data-item-id="${pastry.menuItemId}"] [data-add-item]`).click();
    await page.waitForFunction((n) => document.querySelector("#menu-cart-status")?.textContent.includes(`${n} was added`), pastry.name);
    await page.locator('[data-filter="all"]').click();
    const drinks = menu.filter((i) => i.categoryName !== bakery).slice(0, 2);
    for (const item of drinks) {
        await page.locator(`[data-item-id="${item.menuItemId}"] [data-add-item]`).click();
        await page.waitForFunction((n) => document.querySelector("#menu-cart-status")?.textContent.includes(`${n} was added`), item.name);
    }
    check(`${label} 6: three items were added`, (await page.textContent("#menu-cart-status")).includes("You now have 3 items"));

    // 7. Change quantities in the cart.
    await page.getByRole("link", { name: "View cart" }).click();
    await page.waitForURL(`${BASE}/cart.html`);
    await page.waitForSelector(".cart-line");
    await page.getByRole("button", { name: `Increase quantity of ${drinks[0].name}` }).click();
    await page.waitForFunction((id) => document.querySelector(`[data-line-id="${id}"] .quantity__input`)?.value === "2", drinks[0].menuItemId);
    const typed = page.getByRole("textbox", { name: `Quantity of ${pastry.name}` });
    await typed.fill("3");
    await typed.press("Enter");
    await page.waitForFunction((id) => document.querySelector(`[data-line-id="${id}"] .quantity__input`)?.value === "3" && !document.getElementById("cart").hasAttribute("aria-busy"), pastry.menuItemId);
    const cart = await readApi(page, (api) => api.cart());
    check(`${label} 7: quantity changes reached the server`,
        cart.items.find((i) => i.menuItemId === drinks[0].menuItemId).quantity === 2 && cart.items.find((i) => i.menuItemId === pastry.menuItemId).quantity === 3 && cart.itemCount === 6);

    // 8. Review the cart total.
    const lineTotals = await page.locator('[data-field="line-total"]').allTextContents();
    const subtotalShown = await page.textContent('[data-field="subtotal"]');
    check(`${label} 8: cart total is the server's and equals the sum of its lines`,
        subtotalShown === money(cart.subtotal) && lineTotals.reduce((s, t) => s + cents(t), 0) === cents(cart.subtotal) && (await page.textContent('[data-field="item-count"]')) === "6 items",
        `${subtotalShown} = ${lineTotals.join(" + ")}`);
    await noteOverflow();
    await shot(page, `journey-cart-${label}`);

    // 9. Proceed to checkout.
    await page.click("#checkout-button");
    await page.waitForURL(`${BASE}/checkout.html`);
    await page.waitForSelector("#place-order");
    const checkoutRows = await tableRows(page, ".checkout-summary");
    const cartRows = cart.items.map((i) => [i.name, String(i.quantity), money(i.unitPrice), money(i.lineTotal)]);
    check(`${label} 9: checkout shows exactly the cart's items, quantities and totals`,
        JSON.stringify(checkoutRows) === JSON.stringify(cartRows) && (await page.textContent('[data-field="total"]')) === money(cart.subtotal));
    await noteOverflow();

    // 10. Approved simulated payment.
    await page.check("#payment-tok_visa");
    await page.click("#place-order");
    await page.waitForURL(/\/order\.html\?id=/);
    await page.waitForSelector(".order__outcome");
    const orderId = new URL(page.url()).searchParams.get("id");
    const order = await readApi(page, (api, id) => api.order(id), orderId);
    check(`${label} 10: the approved payment completes the order`, order.status === "PAID" && order.payment.status === "COMPLETED" && order.total === cart.subtotal);

    // 11. Confirmation and receipt.
    const expectedRows = order.items.map((i) => [i.name, String(i.quantity), money(i.unitPrice), money(i.lineTotal)]);
    const confirmation = {
        number: await page.textContent('[data-field="order-number"]'),
        receipt: await page.textContent('[data-field="receipt"]'),
        total: await page.textContent('[data-field="total"]'),
        status: await page.textContent(".order-details .status"),
        rows: await tableRows(page, ".order__main"),
    };
    check(`${label} 11: confirmation shows the order number, receipt, items, quantities and total`,
        confirmation.number === order.orderNumber && confirmation.receipt === order.payment.receiptNumber && confirmation.total === money(order.total) &&
        confirmation.status === "Paid" && JSON.stringify(confirmation.rows) === JSON.stringify(expectedRows) && JSON.stringify(expectedRows) === JSON.stringify(cartRows),
        `${confirmation.number} · ${confirmation.receipt} · ${confirmation.total}`);
    await noteOverflow();
    await shot(page, `journey-confirmation-${label}`);

    // 12. Order history.
    await navTo(page, "Orders");
    await page.waitForURL(`${BASE}/orders.html`);
    await page.waitForSelector(".order-list--history");
    const historyRow = page.locator(`[data-order-id="${orderId}"]`);
    const history = {
        number: await historyRow.locator(".order-list__number").textContent(),
        total: await historyRow.locator('[data-field="total"]').textContent(),
        status: await historyRow.locator(".status").nth(0).textContent(),
        payment: await historyRow.locator(".status").nth(1).textContent(),
        receipt: await historyRow.locator('[data-field="receipt"]').textContent(),
    };
    check(`${label} 12: order history lists the same order, total, statuses and receipt`,
        (await page.locator(".order-list--history .order-list__item").count()) === 1 && history.number === confirmation.number && history.total === confirmation.total &&
        history.status === "Paid" && history.payment === "Completed" && history.receipt === confirmation.receipt);
    await noteOverflow();

    // 13. Reopen the completed order.
    await page.getByRole("link", { name: `View order ${order.orderNumber}` }).click();
    await page.waitForURL(`${BASE}/order.html?id=${orderId}`);
    await page.waitForSelector(".order__outcome");
    check(`${label} 13: reopening shows the same order (items, total, receipt) and no payment form`,
        (await page.textContent("h1")) === "Thank you, your order is confirmed" && JSON.stringify(await tableRows(page, ".order__main")) === JSON.stringify(expectedRows) &&
        (await page.textContent('[data-field="receipt"]')) === confirmation.receipt && (await page.textContent('[data-field="total"]')) === confirmation.total &&
        (await page.locator("#retry-payment").count()) === 0);

    // 14. Dashboard shows the recent order.
    await navTo(page, "Dashboard");
    await page.waitForURL(`${BASE}/dashboard.html`);
    await page.waitForSelector(".order-list__item");
    const recent = page.locator(".order-list__item").first();
    check(`${label} 14: dashboard's recent orders shows the same order; the cart is empty`,
        (await recent.getAttribute("data-order-id")) === orderId && (await recent.locator(".order-list__number").textContent()) === confirmation.number &&
        (await recent.locator("dd.price").textContent()) === confirmation.total && (await recent.locator(".status").textContent()) === "Paid" &&
        (await recent.locator('[data-field="receipt"]').textContent()) === confirmation.receipt && (await page.isVisible('[data-field="cart-empty"]')));
    await shot(page, `journey-dashboard-${label}`);

    // 15. Sign out.
    const token = await page.evaluate(() => JSON.parse(sessionStorage.getItem("musecafe.session")).token);
    await signOut(page);
    check(`${label} 15: signing out clears the session and the server forgets the token`,
        (await page.evaluate(() => sessionStorage.getItem("musecafe.session"))) === null &&
        (await page.evaluate(async (t) => (await fetch("/api/orders", { headers: { Authorization: `Bearer ${t}` } })).status, token)) === 401);

    // 16. Sign in again: the order is still there.
    await page.goto(`${BASE}/orders.html`, { waitUntil: "networkidle" });
    await page.fill("#login-email", email);
    await page.fill("#login-password", password);
    await page.press("#login-password", "Enter");
    await page.waitForURL(`${BASE}/orders.html`);
    await page.waitForSelector(".order-list--history");
    const again = page.locator(`[data-order-id="${orderId}"]`);
    check(`${label} 16: after signing in again the order is still available, unchanged`,
        (await again.locator(".order-list__number").textContent()) === confirmation.number && (await again.locator('[data-field="total"]').textContent()) === confirmation.total &&
        (await again.locator('[data-field="receipt"]').textContent()) === confirmation.receipt);
    await again.getByRole("link").click();
    await page.waitForSelector(".order__outcome");
    check(`${label} 16b: the order page still shows the same receipt`, (await page.textContent('[data-field="receipt"]')) === confirmation.receipt);

    // Throughout.
    check(`${label}: no horizontal overflow on any page of the journey`, overflowSeen.length === 0, overflowSeen.join(", "));
    check(`${label}: the session token never appeared in a URL or the console`,
        !requestUrls.some((u) => u.includes(token)) && !consoleText.some((t) => t.includes(token)));
    check(`${label}: nothing was stored in localStorage`, await page.evaluate(() => localStorage.length === 0));
    const unexpected = consoleText.filter((t) => t.startsWith("pageerror") || (t.startsWith("error") && !/status of 401\b/.test(t)));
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

/**
 * Milestone 5 T2: application-lifecycle checks that need control of the server process, in real Chromium
 * (desktop size) against the packaged jar, which this script starts and stops itself on its own throwaway database.
 *
 *  TC-03  Genuine session expiry: the application runs with musecafe.session.duration=PT20S. After signing in, the
 *         customer does nothing until the session's own expiry time has passed. No logout is called and the token is
 *         not altered. The server then answers 401 for that token, and the website returns the customer to the login
 *         page with the "session has ended" notice, then back after signing in.
 *  TC-17  Persistence across an application restart: an account, a paid order and a cart are created; the
 *         application is stopped and started again on the same database. The old in-memory session is refused; after
 *         signing in again the order (number, total, receipt) and the cart are unchanged.
 *
 *   mvn -DskipTests package
 *   SCREENSHOT_DIR=target/browser-tests/shots node src/test/browser/lifecycle.e2e.mjs   (or: tools/run-browser-tests.sh lifecycle)
 *
 * Uses port 18081 (LIFECYCLE_PORT) and target/browser-tests-lifecycle/ (deleted first); never ./data.
 */
import { createRequire } from "node:module";
import { spawn } from "node:child_process";
import { mkdirSync, rmSync, openSync } from "node:fs";
import { resolve } from "node:path";

const require = createRequire(import.meta.url);
const { chromium } = require("playwright");

const PORT = Number(process.env.LIFECYCLE_PORT ?? 18081);
const BASE = `http://localhost:${PORT}`;
const SHOTS = process.env.SCREENSHOT_DIR ?? "";
const JAR = resolve("target/musecafe-prototype-0.1.0-SNAPSHOT.jar");
const DIR = resolve("target/browser-tests-lifecycle");
const DB_URL = `jdbc:h2:file:${DIR}/musecafe`;
const SESSION = "PT20S";
if (SHOTS) mkdirSync(SHOTS, { recursive: true });
rmSync(DIR, { recursive: true, force: true });
mkdirSync(DIR, { recursive: true });

const results = [];
function check(name, condition, detail = "") {
    results.push({ name, ok: Boolean(condition), detail });
    console.log(`${condition ? "PASS" : "FAIL"}  ${name}${detail ? `  (${detail})` : ""}`);
}
const path = (page) => { const u = new URL(page.url()); return u.pathname + u.search; };
const shot = async (page, name) => { if (SHOTS) await page.screenshot({ path: `${SHOTS}/${name}.png`, fullPage: false }); };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

let app = null;
async function startApp(tag, sessionDuration) {
    const log = openSync(`${DIR}/app-${tag}.log`, "w");
    app = spawn("java", ["-jar", JAR, `--server.port=${PORT}`, `--spring.datasource.url=${DB_URL}`, `--musecafe.session.duration=${sessionDuration}`],
        { stdio: ["ignore", log, log] });
    for (let i = 0; i < 120; i++) {
        try { if ((await fetch(`${BASE}/health`)).ok) return; } catch { /* starting */ }
        await sleep(500);
    }
    throw new Error("application did not start");
}
async function stopApp() {
    if (!app) return;
    const exited = new Promise((r) => app.once("exit", r));
    app.kill("SIGTERM");
    await exited;
    app = null;
    for (let i = 0; i < 40; i++) {
        try { await fetch(`${BASE}/health`); await sleep(250); } catch { return; } // refused: the port is closed
    }
}
process.on("exit", () => { if (app) app.kill("SIGKILL"); });

async function signIn(page, email, password) {
    await page.fill("#login-email", email);
    await page.fill("#login-password", password);
    await page.press("#login-password", "Enter");
}
const storedSession = (page) => page.evaluate(() => JSON.parse(sessionStorage.getItem("musecafe.session") ?? "null"));
const statusWith = (page, url, token) => page.evaluate(async ([u, t]) => (await fetch(u, { headers: { Authorization: `Bearer ${t}` } })).status, [url, token]);

const browser = await chromium.launch();
try {
    const page = await (await browser.newContext({ viewport: { width: 1280, height: 900 } })).newPage();
    const requests = [];
    page.on("request", (r) => requests.push(`${r.method()} ${new URL(r.url()).pathname}`));
    const consoleText = [];
    page.on("console", (m) => consoleText.push(`${m.type()}: ${m.text()}`));
    page.on("pageerror", (e) => consoleText.push(`pageerror: ${e.message}`));
    const email = `lifecycle-${Date.now()}@example.com`;
    const password = "correct horse battery";

    // ---------- TC-03: genuine expiry ----------
    console.log(`\n=== TC-03 genuine session expiry (musecafe.session.duration=${SESSION}) ===`);
    await startApp("expiry", SESSION);
    await page.goto(`${BASE}/login.html#register`, { waitUntil: "networkidle" });
    await page.fill("#register-first-name", "Lena");
    await page.fill("#register-last-name", "Lifecycle");
    await page.fill("#register-email", email);
    await page.fill("#register-password", password);
    await page.fill("#register-confirm-password", password);
    await page.getByRole("button", { name: "Create account" }).click();
    await page.waitForURL(`${BASE}/dashboard.html`);
    const session = await storedSession(page);
    const issued = Date.now();
    check("TC-03: right after signing in the session works (GET /api/me 200)", (await statusWith(page, "/api/me", session.token)) === 200,
        `expiresAt ${session.expiresAt}`);
    // Do nothing until the server-side expiry (20 s) has passed.
    await sleep(Math.max(0, issued + 23_000 - Date.now()));
    const tokenNow = (await storedSession(page))?.token;
    check("TC-03: the browser still holds the same, unaltered token (no logout, no tampering)",
        tokenNow === session.token && !requests.some((r) => r === "POST /api/auth/logout"));
    check("TC-03: after its lifetime the same token is refused by the server (401)", (await statusWith(page, "/api/me", session.token)) === 401);
    await page.goto(`${BASE}/orders.html`);
    await page.waitForURL(/\/login\.html/);
    check("TC-03: opening a protected page with the expired session returns to login with next and expired=1",
        path(page) === "/login.html?next=%2Forders.html&expired=1", path(page));
    check("TC-03: the 'session has ended' notice is shown and the stale session is cleared",
        (await page.getByText("Your session has ended").isVisible()) && (await storedSession(page)) === null);
    await shot(page, "TC-03-genuine-expiry-login-notice");
    await signIn(page, email, password);
    await page.waitForURL(`${BASE}/orders.html`);
    check("TC-03: signing in again returns to the requested page", path(page) === "/orders.html");
    await stopApp();

    // ---------- TC-17: persistence across a restart ----------
    console.log("\n=== TC-17 persistence across an application restart ===");
    await startApp("before-restart", "PT30M");
    await page.goto(`${BASE}/login.html`, { waitUntil: "networkidle" });
    await signIn(page, email, password);
    await page.waitForURL(`${BASE}/dashboard.html`);
    const menu = (await (await fetch(`${BASE}/api/menu`)).json()).data;
    const placed = await page.evaluate(async (m) => {
        const { api } = await import("/js/layout.js");
        await api.addToCart(m[0].menuItemId, 2);
        await api.addToCart(m[1].menuItemId, 1);
        const order = await api.checkout("tok_visa", `checkout-${crypto.randomUUID()}`);
        const cart = await api.addToCart(m[2].menuItemId, 3);
        return { order, cart };
    }, menu);
    const oldToken = (await storedSession(page)).token;
    check("TC-17: before the restart there is a paid order and a cart", placed.order.status === "PAID" && placed.cart.itemCount === 3,
        `${placed.order.orderNumber}, receipt ${placed.order.payment.receiptNumber}`);
    await stopApp();
    check("TC-17: the application was stopped (port closed)", await fetch(`${BASE}/health`).then(() => false, () => true));
    await startApp("after-restart", "PT30M");
    check("TC-17: the old in-memory session is refused after the restart (401)", (await statusWith(page, "/api/orders", oldToken)) === 401);
    await page.goto(`${BASE}/orders.html`);
    await page.waitForURL(/\/login\.html/);
    check("TC-17: the website sends the customer back to login (expired=1)", path(page) === "/login.html?next=%2Forders.html&expired=1");
    await signIn(page, email, password);
    await page.waitForURL(`${BASE}/orders.html`);
    await page.waitForSelector(".order-list--history");
    const row = page.locator(`[data-order-id="${placed.order.orderId}"]`);
    check("TC-17: after the restart the order is still listed with the same number, total and receipt",
        (await row.locator(".order-list__number").textContent()) === placed.order.orderNumber && (await row.locator('[data-field="total"]').textContent()) === `$${placed.order.total}` &&
        (await row.locator('[data-field="receipt"]').textContent()) === placed.order.payment.receiptNumber);
    await shot(page, "TC-17-order-history-after-restart");
    await row.getByRole("link").click();
    await page.waitForSelector(".order__outcome");
    check("TC-17: the order page after the restart shows the same items and receipt",
        (await page.textContent('[data-field="receipt"]')) === placed.order.payment.receiptNumber && (await page.locator(".order__main tbody tr").count()) === placed.order.items.length);
    const cartAfter = await page.evaluate(async () => { const { api } = await import("/js/layout.js"); return api.cart(); });
    check("TC-17: the cart survived the restart unchanged", cartAfter.itemCount === 3 && cartAfter.items[0].menuItemId === menu[2].menuItemId && cartAfter.subtotal === placed.cart.subtotal);
    const unexpected = consoleText.filter((t) => t.startsWith("pageerror") || (t.startsWith("error") && !/status of 401\b/.test(t)));
    check("no JavaScript errors or unexpected console errors", unexpected.length === 0, unexpected.join(" | "));
} finally {
    await browser.close();
    await stopApp();
}

const failed = results.filter((r) => !r.ok);
console.log(`\n${results.length - failed.length}/${results.length} checks passed`);
if (failed.length) {
    console.log("FAILED:\n" + failed.map((f) => `  ${f.name} ${f.detail}`).join("\n"));
    process.exit(1);
}

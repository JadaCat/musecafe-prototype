/**
 * Milestone 5 T2: checks that close coverage gaps found in the T1 functional test matrix, in real Chromium at
 * desktop, tablet and mobile sizes, against the real backend (no mocked responses).
 *
 *  TC-19  Unavailable menu items: an item made unavailable in the throwaway database disappears from the menu
 *         (the API lists orderable items only); adding an item that became unavailable after the page loaded is
 *         refused by the server (409) and the card turns unavailable; nothing reaches the cart.
 *  TC-06  The 99-unit maximum through the website: typing 99 is accepted, + is disabled at 99, typing 100 is refused
 *         without a request, and adding one more from the menu is refused by the server (400).
 *  TC-14  The dashboard shows the five most recent orders when more exist; order history shows all of them.
 *  TC-01  Observation (records current behaviour, not a requirement): the API accepts a 1-character password and a
 *         malformed e-mail, which only the website refuses.
 *
 *   BASE_URL=http://localhost:18080 H2_JAR=… DB_URL="jdbc:h2:file:$PWD/target/…;AUTO_SERVER=TRUE" \
 *   SCREENSHOT_DIR=… node src/test/browser/coverage-gaps.e2e.mjs        (or: tools/run-browser-tests.sh coverage-gaps)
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
const shot = async (page, name, fullPage = false) => { if (SHOTS) await page.screenshot({ path: `${SHOTS}/${name}.png`, fullPage }); };
const overflow = (page) => page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
const api = (page, fn, arg) => page.evaluate(async ([src, a]) => {
    const { api } = await import("/js/layout.js");
    return new Function("api", "a", `return (${src})(api, a);`)(api, a);
}, [fn.toString(), arg]);
const status = (page, fn, arg) => page.evaluate(async ([src, a]) => {
    const { api } = await import("/js/layout.js");
    try { await new Function("api", "a", `return (${src})(api, a);`)(api, a); return 200; } catch (e) { return e.status; }
}, [fn.toString(), arg]);

async function signUp(page, label, tag) {
    const email = `gaps-${tag}-${label}-${Date.now()}@example.com`;
    await page.goto(`${BASE}/login.html`, { waitUntil: "networkidle" });
    await page.evaluate(async (email) => {
        await fetch("/api/accounts", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ email, password: "correct horse", firstName: "Gale", lastName: "Gaps" }) });
    }, email);
    await page.fill("#login-email", email);
    await page.fill("#login-password", "correct horse");
    await page.press("#login-password", "Enter");
    await page.waitForURL(`${BASE}/dashboard.html`);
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
    const item = (name) => menu.find((i) => i.name === name);
    const coldBrew = item("Cold Brew"), espresso = item("Espresso"), latte = item("Matcha Latte") ?? menu[4];
    await signUp(page, label, "a");

    // ---------- TC-19: unavailable menu items on the real backend ----------
    setAvailable(coldBrew.name, false);
    try {
        const listed = (await (await fetch(`${BASE}/api/menu`)).json()).data;
        await page.goto(`${BASE}/menu.html`, { waitUntil: "networkidle" });
        check(`TC-19 ${label}: an item made unavailable is no longer offered (API and menu page)`,
            !listed.some((i) => i.menuItemId === coldBrew.menuItemId) && (await page.locator(`[data-item-id="${coldBrew.menuItemId}"]`).count()) === 0 &&
            listed.length === menu.length - 1, `${listed.length} of ${menu.length} items listed`);
        const apiAdd = await status(page, (api, id) => api.addToCart(id, 1), coldBrew.menuItemId);
        check(`TC-19 ${label}: the server refuses to add the unavailable item (409)`, apiAdd === 409, String(apiAdd));
    } finally {
        setAvailable(coldBrew.name, true);
    }
    // Item available when the page loads, unavailable by the time the customer clicks.
    await page.goto(`${BASE}/menu.html`, { waitUntil: "networkidle" });
    setAvailable(coldBrew.name, false);
    try {
        await page.locator(`[data-item-id="${coldBrew.menuItemId}"] [data-add-item]`).click();
        await page.waitForSelector(`[data-item-id="${coldBrew.menuItemId}"][data-available="false"]`);
        const card = page.locator(`[data-item-id="${coldBrew.menuItemId}"]`);
        const cart = await api(page, (api) => api.cart());
        check(`TC-19 ${label}: adding an item that just became unavailable is refused and the card turns unavailable`,
            (await page.textContent("#menu-cart-status")).includes("has just become unavailable") && (await card.locator(".menu-item__availability").textContent()) === "Unavailable" &&
            (await card.locator("[data-add-item]").isDisabled()) && !cart.items.some((i) => i.menuItemId === coldBrew.menuItemId));
        await card.scrollIntoViewIfNeeded();
        await shot(page, `TC-19-menu-item-became-unavailable-${label}`);
    } finally {
        setAvailable(coldBrew.name, true);
    }

    // ---------- TC-06: the 99-unit maximum through the website ----------
    await api(page, (api, id) => api.addToCart(id, 1), espresso.menuItemId);
    await page.goto(`${BASE}/cart.html`, { waitUntil: "networkidle" });
    const qty = page.getByRole("textbox", { name: `Quantity of ${espresso.name}` });
    await qty.fill("99");
    await qty.press("Enter");
    // Wait for the server-confirmed re-render (the typed "99" is in the field before the server answers).
    await page.waitForFunction(() => document.querySelector("#cart-status")?.textContent.includes("quantity updated to 99"));
    const at99 = await api(page, (api) => api.cart());
    const plus = page.getByRole("button", { name: `Increase quantity of ${espresso.name}` });
    check(`TC-06 ${label}: typing 99 (the maximum) is accepted by the server`, at99.items[0].quantity === 99 && (await page.textContent('[data-field="item-count"]')) === "99 items");
    // Known defect DEF-T2-01 (reported, not fixed in T2): after a typed update the + button is left enabled.
    check(`TC-06 ${label}: + is disabled at 99 after typing 99 [DEF-T2-01]`, await plus.isDisabled());
    await shot(page, `TC-06-cart-at-99-${label}`);
    let pressRequests = 0;
    const countPress = (r) => { if (r.method() !== "GET" && r.url().includes("/api/cart")) pressRequests++; };
    page.on("request", countPress);
    if (!(await plus.isDisabled())) await plus.click();
    page.off("request", countPress);
    check(`TC-06 ${label}: pressing + at 99 sends nothing and the limit holds`,
        pressRequests === 0 && (await api(page, (api) => api.cart())).items[0].quantity === 99 &&
        ((await plus.isDisabled()) || /at most 99/.test(await page.textContent(".cart-line__error"))));
    // The same limit reached with the + button (no typing): the re-rendered + is disabled.
    await api(page, (api, id) => api.setCartQuantity(id, 98), espresso.menuItemId);
    await page.reload({ waitUntil: "networkidle" });
    await page.getByRole("button", { name: `Increase quantity of ${espresso.name}` }).click();
    await page.waitForFunction(() => document.querySelector("#cart-status")?.textContent.includes("quantity updated to 99"));
    check(`TC-06 ${label}: reaching 99 with the + button disables +`, await page.getByRole("button", { name: `Increase quantity of ${espresso.name}` }).isDisabled());
    let sent = 0;
    const count = (r) => { if (r.method() !== "GET" && r.url().includes("/api/cart")) sent++; };
    page.on("request", count);
    await qty.fill("100");
    await qty.press("Enter");
    page.off("request", count);
    check(`TC-06 ${label}: typing 100 is explained and never sent`, sent === 0 && /at most 99/.test(await page.textContent(".cart-line__error")));
    await page.goto(`${BASE}/menu.html`, { waitUntil: "networkidle" });
    await page.locator(`[data-item-id="${espresso.menuItemId}"] [data-add-item]`).click();
    await page.waitForSelector("#menu-cart-status .notice");
    const after = await api(page, (api) => api.cart());
    check(`TC-06 ${label}: adding one more from the menu is refused by the server and the line stays at 99`,
        /at most 99/.test(await page.textContent("#menu-cart-status")) && after.items[0].quantity === 99, (await page.textContent("#menu-cart-status")).replace(/\s+/g, " ").trim());
    await api(page, (api) => api.clearCart());

    // ---------- TC-14: the dashboard's five most recent orders ----------
    for (let n = 0; n < 7; n++) {
        await api(page, async (api, a) => { await api.addToCart(a.id, a.q); return api.checkout("tok_visa", `checkout-${crypto.randomUUID()}`); }, { id: latte.menuItemId, q: n + 1 });
    }
    const all = await api(page, (api) => api.orders());
    await page.goto(`${BASE}/dashboard.html`, { waitUntil: "networkidle" });
    await page.waitForSelector(".order-list__item");
    const shown = await page.locator(".order-list__item").evaluateAll((lis) => lis.map((li) => li.dataset.orderId));
    check(`TC-14 ${label}: with 7 orders the dashboard shows exactly the 5 most recent, newest first`,
        all.length === 7 && shown.length === 5 && shown.join() === all.slice(0, 5).map((o) => o.orderId).join(), `${shown.length} shown of ${all.length}`);
    check(`TC-14 ${label}: dashboard totals equal the server's`,
        JSON.stringify(await page.locator(".order-list__item dd.price").allTextContents()) === JSON.stringify(all.slice(0, 5).map((o) => `$${o.total}`)));
    await shot(page, `TC-14-dashboard-five-of-seven-${label}`, true);
    await page.getByRole("link", { name: "View all orders" }).click();
    await page.waitForSelector(".order-list--history");
    check(`TC-14 ${label}: order history lists all 7`, (await page.locator(".order-list--history .order-list__item").count()) === 7 && (await page.textContent('[data-field="order-count"]')) === "7 orders");
    check(`${label}: no horizontal overflow`, (await overflow(page)) === 0);

    // ---------- TC-01 observation: API validation is more lenient than the website's ----------
    const lenient = await page.evaluate(async (stamp) => {
        const post = (body) => fetch("/api/accounts", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) }).then((r) => r.status);
        return {
            shortPassword: await post({ email: `short-${stamp}@example.com`, password: "x", firstName: "A", lastName: "B" }),
            badEmail: await post({ email: `not-an-email-${stamp}`, password: "correct horse", firstName: "A", lastName: "B" }),
            blankPassword: await post({ email: `blank-${stamp}@example.com`, password: " ", firstName: "A", lastName: "B" }),
        };
    }, `${label}-${Date.now()}`);
    check(`TC-01 ${label} (observation): the API accepts a 1-character password and a malformed e-mail; only blank values are refused`,
        lenient.shortPassword === 201 && lenient.badEmail === 201 && lenient.blankPassword === 400, JSON.stringify(lenient));

    const expected = /^error: Failed to load resource: the server responded with a status of (400|409)\b/;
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

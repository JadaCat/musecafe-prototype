/**
 * Milestone 5 T2: checks that close coverage gaps found in the T1 functional test matrix, in real Chromium at
 * desktop, tablet and mobile sizes, against the real backend (no mocked responses).
 *
 *  TC-19  Unavailable menu items: an item made unavailable in the throwaway database disappears from the menu
 *         (the API lists orderable items only); adding an item that became unavailable after the page loaded is
 *         refused by the server (409) and the card turns unavailable; nothing reaches the cart.
 *  TC-06  The 99-unit maximum through the website, with regression checks for defect DEF-T2-01: typing 99 and Enter
 *         disables +; + at 99 sends nothing; − re-enables +; repeated Enter sends one update; rapid typed and
 *         clicked changes leave every control matching the server; keyboard + and − work; typing 100 is refused
 *         without a request; the server refuses a 100th unit from the menu (400); + stays disabled on an unavailable
 *         line after a typed change.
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

    // ---------- TC-06: the 99-unit maximum through the website (with DEF-T2-01 regression checks) ----------
    await api(page, (api, id) => api.addToCart(id, 1), espresso.menuItemId);
    await page.goto(`${BASE}/cart.html`, { waitUntil: "networkidle" });
    const qty = page.getByRole("textbox", { name: `Quantity of ${espresso.name}` });
    const plus = page.getByRole("button", { name: `Increase quantity of ${espresso.name}` });
    // The − button (named "Decrease quantity of …", or "Remove … (quantity 1)" at quantity 1).
    const minus = page.locator('.quantity [aria-label^="Decrease quantity"], .quantity [aria-label^="Remove"]');
    let mutations = 0;
    page.on("request", (r) => { if (r.method() !== "GET" && r.url().includes("/api/cart")) mutations++; });
    // Waits for the server-confirmed re-render (the typed text is in the field before the server answers).
    const confirmed = (n) => page.waitForFunction((n) => document.querySelector("#cart-status")?.textContent.includes(`quantity updated to ${n}`) &&
        !document.getElementById("cart").hasAttribute("aria-busy"), n);
    const settle = () => page.waitForFunction(() => !document.getElementById("cart").hasAttribute("aria-busy")).then(() => page.waitForTimeout(250));
    /** Every control must match the server's line: + disabled exactly at 99 (or unavailable), − enabled above 0. */
    const controlsMatchServer = async () => {
        const server = (await api(page, (api) => api.cart())).items[0];
        const ui = await page.evaluate(() => ({
            qty: document.querySelector(".quantity__input").value,
            plus: document.querySelector('[aria-label^="Increase quantity"]').disabled,
            minus: document.querySelector('.quantity [aria-label^="Decrease quantity"], .quantity [aria-label^="Remove"]').disabled,
            remove: document.querySelector(".cart-line__remove").disabled,
            readOnly: document.querySelector(".quantity__input").readOnly,
            busy: document.getElementById("cart").hasAttribute("aria-busy"),
        }));
        const ok = ui.qty === String(server.quantity) && ui.plus === (server.quantity >= 99 || !server.orderable) && ui.minus === false &&
            ui.remove === false && ui.readOnly === false && ui.busy === false;
        return { ok, detail: `server ${server.quantity}, field ${ui.qty}, + ${ui.plus ? "disabled" : "enabled"}` };
    };

    // 1. Typing 99 and pressing Enter disables + (DEF-T2-01: it used to stay enabled).
    mutations = 0;
    await qty.fill("99");
    await qty.press("Enter");
    await confirmed(99);
    await page.waitForTimeout(250); // give a late duplicate "change" cycle time to act, as it did before the fix
    const at99 = await api(page, (api) => api.cart());
    check(`TC-06 ${label}: typing 99 (the maximum) is accepted by the server with one request`,
        at99.items[0].quantity === 99 && mutations === 1 && (await page.textContent('[data-field="item-count"]')) === "99 items", `${mutations} request(s)`);
    check(`TC-06 ${label}: + is disabled at 99 after typing 99 [DEF-T2-01 regression]`, await plus.isDisabled());
    await shot(page, `TC-06-cart-at-99-${label}`);

    // 2. Clicking + at 99 does not submit another request.
    mutations = 0;
    await plus.click({ force: true, timeout: 1000 }).catch(() => {});
    await plus.dispatchEvent("click").catch(() => {});
    await page.waitForTimeout(300);
    check(`TC-06 ${label}: clicking + at 99 submits no request and the quantity stays 99`,
        mutations === 0 && (await api(page, (api) => api.cart())).items[0].quantity === 99);

    // 3. Decreasing the quantity enables + again.
    await minus.click();
    await confirmed(98);
    check(`TC-06 ${label}: decreasing to 98 enables + again`, !(await plus.isDisabled()) && (await qty.inputValue()) === "98");
    await plus.click();
    await confirmed(99);
    check(`TC-06 ${label}: reaching 99 with the + button disables + again`, await plus.isDisabled());

    // 4. Repeated Enter presses do not cause duplicate updates.
    mutations = 0;
    await qty.fill("50");
    await qty.press("Enter");
    await qty.press("Enter").catch(() => {});
    await qty.press("Enter").catch(() => {});
    await confirmed(50);
    await page.waitForTimeout(250);
    const afterRepeat = mutations;
    await qty.press("Enter").catch(() => {}); // the same value again once settled: nothing to send
    await page.waitForTimeout(300);
    check(`TC-06 ${label}: pressing Enter repeatedly sends one update; Enter on the confirmed value sends none`,
        afterRepeat === 1 && mutations === 1 && (await api(page, (api) => api.cart())).items[0].quantity === 50, `${afterRepeat} then ${mutations} request(s)`);

    // 5. Rapid quantity changes leave the controls in the correct state.
    mutations = 0;
    await qty.fill("97");
    await qty.press("Enter");
    for (let n = 0; n < 4; n++) await plus.click({ force: true, timeout: 300 }).catch(() => {});
    await settle();
    const rapid1 = await controlsMatchServer();
    await qty.fill("99");
    await qty.press("Enter");
    await minus.click({ force: true, timeout: 300 }).catch(() => {});
    await qty.press("Enter").catch(() => {});
    await settle();
    const rapid2 = await controlsMatchServer();
    // Drive it to 99 deliberately, then check the final state once more.
    await qty.fill("99");
    await qty.press("Enter");
    await settle();
    const rapid3 = await controlsMatchServer();
    check(`TC-06 ${label}: after rapid typed and clicked changes every control matches the server (no stale enabled/disabled state)`,
        rapid1.ok && rapid2.ok && rapid3.ok && (await api(page, (api) => api.cart())).items[0].quantity === 99 && (await plus.isDisabled()),
        `${rapid1.detail}; ${rapid2.detail}; ${rapid3.detail}`);

    // Keyboard: + and − still work from the keyboard.
    await minus.focus();
    await page.keyboard.press("Enter");
    await confirmed(98);
    await plus.focus();
    await page.keyboard.press("Space");
    await confirmed(99);
    check(`TC-06 ${label}: + and − still work from the keyboard`, (await plus.isDisabled()) && (await qty.inputValue()) === "99");

    // Limits outside the cart page (unchanged behaviour).
    mutations = 0;
    await qty.fill("100");
    await qty.press("Enter");
    await page.waitForTimeout(200);
    check(`TC-06 ${label}: typing 100 is explained and never sent`, mutations === 0 && /at most 99/.test(await page.textContent(".cart-line__error")));
    await page.goto(`${BASE}/menu.html`, { waitUntil: "networkidle" });
    await page.locator(`[data-item-id="${espresso.menuItemId}"] [data-add-item]`).click();
    await page.waitForSelector("#menu-cart-status .notice");
    const after = await api(page, (api) => api.cart());
    check(`TC-06 ${label}: adding one more from the menu is refused by the server and the line stays at 99`,
        /at most 99/.test(await page.textContent("#menu-cart-status")) && after.items[0].quantity === 99, (await page.textContent("#menu-cart-status")).replace(/\s+/g, " ").trim());

    // The same overlap could re-enable + on an unavailable line after a typed change: it must stay disabled.
    await api(page, (api, id) => api.setCartQuantity(id, 3), espresso.menuItemId);
    setAvailable(espresso.name, false);
    try {
        await page.goto(`${BASE}/cart.html`, { waitUntil: "networkidle" });
        await qty.fill("2");
        await qty.press("Enter");
        await confirmed(2);
        await page.waitForTimeout(250);
        check(`TC-06 ${label}: after a typed change on an unavailable line + stays disabled`, (await plus.isDisabled()) && (await qty.inputValue()) === "2");
    } finally {
        setAvailable(espresso.name, true);
    }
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

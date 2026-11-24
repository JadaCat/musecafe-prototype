/**
 * Browser test for Milestone 3 F4: the shopping cart in real Chromium at desktop, tablet and mobile sizes.
 *
 * Real API throughout. Unavailable cart lines are produced on the real backend by marking a menu item unavailable
 * in the throwaway H2 database (H2_JAR + DB_URL, AUTO_SERVER mode); without them the test falls back to a mocked
 * cart response for that part. page.route is otherwise used only for failures, slow responses and a 409 race.
 *
 *   java -jar target/musecafe-prototype-0.1.0-SNAPSHOT.jar --server.port=18080 \
 *        "--spring.datasource.url=jdbc:h2:file:$PWD/target/demo-f4/musecafe;AUTO_SERVER=TRUE"
 *   BASE_URL=http://localhost:18080 SCREENSHOT_DIR=target/demo-f4/shots \
 *   H2_JAR=~/.m2/repository/com/h2database/h2/2.2.224/h2-2.2.224.jar \
 *   DB_URL="jdbc:h2:file:$PWD/target/demo-f4/musecafe;AUTO_SERVER=TRUE" node src/test/browser/cart.e2e.mjs
 *
 * DB_URL must point under target/: the development database (./data) is never touched. Exits 1 on any failure.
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
if (DB_URL && (!DB_URL.includes("/target/") || DB_URL.includes("/data/musecafedb"))) {
    console.error("DB_URL must be a throwaway database under target/, never ./data");
    process.exit(2);
}
const realUnavailable = Boolean(H2_JAR && DB_URL);

function sql(statement) {
    return execFileSync("java", ["-cp", H2_JAR, "org.h2.tools.Shell", "-url", DB_URL, "-user", "sa", "-password", "", "-sql", statement],
        { encoding: "utf8", stdio: ["ignore", "pipe", "pipe"] });
}
const setAvailable = (name, available) => sql(`UPDATE MENU_ITEMS SET AVAILABLE = ${available ? "TRUE" : "FALSE"} WHERE NAME = '${name.replace(/'/g, "''")}'`);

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

const serverCart = (page) => page.evaluate(async () => { const { api } = await import("/js/layout.js"); return api.cart(); });
const addViaApi = (page, id, quantity = 1) => page.evaluate(async ([id, q]) => { const { api } = await import("/js/layout.js"); return api.addToCart(id, q); }, [id, quantity]);
const lineSel = (id) => `[data-line-id="${id}"]`;
async function lineState(page, id) {
    return page.locator(lineSel(id)).evaluate((el) => ({
        name: el.querySelector(".cart-line__name").textContent,
        unit: el.querySelector('[data-field="unit-price"]').textContent,
        qty: el.querySelector(".quantity__input").value,
        total: el.querySelector('[data-field="line-total"]').textContent,
        status: el.querySelector(".status").textContent,
        available: el.dataset.available,
    }));
}
const summaryState = (page) => page.evaluate(() => ({
    count: document.querySelector('[data-field="item-count"]')?.textContent,
    subtotal: document.querySelector('[data-field="subtotal"]')?.textContent,
    checkoutTag: document.getElementById("checkout-button")?.tagName,
    checkoutDisabled: document.getElementById("checkout-button")?.disabled ?? null,
    checkoutHref: document.getElementById("checkout-button")?.getAttribute("href"),
    reason: document.getElementById("checkout-reason")?.textContent ?? null,
}));
const statusText = (page) => page.textContent("#cart-status");

async function run(label, contextOptions) {
    const browser = await chromium.launch();
    const context = await browser.newContext(contextOptions);
    const page = await context.newPage();
    const consoleText = [];
    page.on("console", (m) => consoleText.push(`${m.type()}: ${m.text()}`));
    page.on("pageerror", (e) => consoleText.push(`pageerror: ${e.message}`));
    let mutations = [];
    page.on("request", (r) => { if (/\/api\/cart/.test(r.url()) && r.method() !== "GET") mutations.push(`${r.method()} ${new URL(r.url()).pathname}`); });
    const { width, height } = contextOptions.viewport;
    console.log(`\n=== ${label} (${width}x${height}) ===`);

    const menu = (await (await fetch(`${BASE}/api/menu`)).json()).data;
    const byName = (name) => menu.find((i) => i.name === name) ?? menu[0];
    const cap = byName("Cappuccino");
    const cro = byName("Butter Croissant");
    const coldBrew = byName("Cold Brew");
    const espresso = byName("Espresso");

    // Signed out → login first.
    await page.goto(`${BASE}/cart.html`, { waitUntil: "networkidle" });
    check(`${label}: the cart requires signing in`, path(page) === "/login.html?next=%2Fcart.html");
    const email = `f4-${label}-${Date.now()}@example.com`;
    await page.evaluate(async (email) => {
        await fetch("/api/accounts", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ email, password: "correct horse", firstName: "Cara", lastName: "Cart" }) });
    }, email);
    await page.fill("#login-email", email);
    await page.fill("#login-password", "correct horse");
    await page.press("#login-password", "Enter");
    await page.waitForURL(`${BASE}/cart.html`);
    await page.waitForSelector("#cart .state, #cart .cart-list");

    // 1. Empty cart.
    let summary = await summaryState(page);
    check(`${label}: empty cart state with a way to the menu`, (await page.getByRole("heading", { name: "Your cart is empty" }).isVisible()) && (await page.getByRole("link", { name: "Browse the menu" }).getAttribute("href")) === "/menu.html");
    check(`${label}: empty cart: checkout disabled and explained`, summary.checkoutTag === "BUTTON" && summary.checkoutDisabled === true && /cart is empty/.test(summary.reason) && summary.count === "0 items" && summary.subtotal === "$0.00");
    await shot(page, `cart-empty-${label}`, false);

    // 2. Add products from the menu, then View cart.
    await page.goto(`${BASE}/menu.html`, { waitUntil: "networkidle" });
    for (const item of [cap, cro]) {
        await page.locator(`[data-item-id="${item.menuItemId}"] [data-add-item]`).click();
        await page.waitForFunction((name) => document.querySelector("#menu-cart-status")?.textContent.includes(`${name} was added`), item.name);
    }
    await page.getByRole("link", { name: "View cart" }).click();
    await page.waitForURL(`${BASE}/cart.html`);
    await page.waitForSelector(".cart-line");

    // 3. Viewing the cart: every field from the server.
    let server = await serverCart(page);
    const capLine = await lineState(page, cap.menuItemId);
    summary = await summaryState(page);
    check(`${label}: items added from the menu are in the cart`, (await page.locator(".cart-line").count()) === 2 && server.items.length === 2);
    check(`${label}: line shows name, unit price, quantity, line total and availability`,
        capLine.name === cap.name && capLine.unit === `${money(cap.price)} each` && capLine.qty === "1" && capLine.total === money(server.items[0].lineTotal) && capLine.status === "Available",
        JSON.stringify(capLine));
    check(`${label}: summary shows total quantity and the server subtotal`, summary.count === "2 items" && summary.subtotal === money(server.subtotal), `${summary.count} ${summary.subtotal}`);
    check(`${label}: checkout is a link to /checkout.html`, summary.checkoutTag === "A" && summary.checkoutHref === "/checkout.html" && summary.reason === null);
    check(`${label}: Continue shopping links to the menu`, (await page.getByRole("link", { name: "Continue shopping" }).getAttribute("href")) === "/menu.html");
    check(`${label}: quantity controls have accessible names`,
        (await page.getByRole("button", { name: `Increase quantity of ${cap.name}` }).count()) === 1 &&
        (await page.getByRole("textbox", { name: `Quantity of ${cap.name}` }).count()) === 1 &&
        (await page.getByRole("button", { name: `Remove ${cap.name} from your cart` }).count()) === 1);
    check(`${label}: no horizontal overflow`, (await overflow(page)) === 0);
    check(`${label}: nothing is stored in localStorage`, await page.evaluate(() => localStorage.length === 0 && Object.keys(sessionStorage).join() === "musecafe.session"));
    await shot(page, `cart-${label}`);

    // 4. Increase with the keyboard; focus stays; server confirms.
    mutations = [];
    const inc = page.getByRole("button", { name: `Increase quantity of ${cap.name}` });
    await inc.focus();
    await page.keyboard.press("Enter");
    await page.waitForFunction((sel) => document.querySelector(`${sel} .quantity__input`).value === "2", lineSel(cap.menuItemId));
    server = await serverCart(page);
    const afterInc = await lineState(page, cap.menuItemId);
    check(`${label}: + (keyboard) raises the quantity via PUT, totals from the server`,
        mutations.join() === `PUT /api/cart/items/${cap.menuItemId}` && afterInc.total === money(server.items.find((i) => i.menuItemId === cap.menuItemId).lineTotal) && (await summaryState(page)).subtotal === money(server.subtotal));
    check(`${label}: focus stays on the + button`, await page.evaluate((name) => document.activeElement?.getAttribute("aria-label") === `Increase quantity of ${name}`, cap.name));
    check(`${label}: the update is announced`, (await statusText(page)).includes(`${cap.name} quantity updated to 2`) && (await page.getAttribute("#cart-status", "aria-live")) === "polite");

    // 5. Typed quantity, invalid input, Escape.
    const qty = page.getByRole("textbox", { name: `Quantity of ${cap.name}` });
    await qty.fill("5");
    await qty.press("Enter");
    await page.waitForFunction((sel) => document.querySelector(`${sel} .quantity__input`).value === "5" && !document.getElementById("cart").hasAttribute("aria-busy"), lineSel(cap.menuItemId));
    server = await serverCart(page);
    check(`${label}: typing a quantity and pressing Enter updates it`, server.items.find((i) => i.menuItemId === cap.menuItemId).quantity === 5);
    const focusRing = await page.evaluate(() => getComputedStyle(document.activeElement).boxShadow);
    check(`${label}: the quantity field keeps a visible focus ring`, focusRing && focusRing !== "none");
    mutations = [];
    for (const bad of ["abc", "100", "-1"]) {
        await qty.fill(bad);
        await qty.press("Enter");
    }
    const lineError = await page.textContent(`${lineSel(cap.menuItemId)} .cart-line__error`);
    check(`${label}: invalid quantities are explained and never sent`, mutations.length === 0 && /0 to 99|at most 99/.test(lineError) && (await qty.getAttribute("aria-invalid")) === "true", lineError);
    await qty.press("Escape");
    check(`${label}: Escape restores the confirmed quantity`, (await qty.inputValue()) === "5" && (await qty.getAttribute("aria-invalid")) === null);

    // 6. Decrease.
    await page.getByRole("button", { name: `Decrease quantity of ${cap.name}` }).click();
    await page.waitForFunction((sel) => document.querySelector(`${sel} .quantity__input`).value === "4", lineSel(cap.menuItemId));
    check(`${label}: − lowers the quantity`, (await serverCart(page)).items.find((i) => i.menuItemId === cap.menuItemId).quantity === 4);

    // 7. Duplicate requests while an update is in progress.
    mutations = [];
    await page.route("**/api/cart/items/**", async (r) => { await new Promise((x) => setTimeout(x, 700)); await r.continue(); });
    await inc.click();
    const busy = await page.evaluate(() => [document.getElementById("cart").hasAttribute("aria-busy"), document.querySelector('[aria-label^="Increase"]').disabled]);
    await inc.click({ force: true, timeout: 500 }).catch(() => {});
    await page.getByRole("button", { name: `Remove ${cro.name} from your cart` }).click({ force: true, timeout: 500 }).catch(() => {});
    await page.waitForFunction((sel) => document.querySelector(`${sel} .quantity__input`).value === "5" && !document.getElementById("cart").hasAttribute("aria-busy"), lineSel(cap.menuItemId));
    check(`${label}: one request at a time while an update runs`, mutations.length === 1 && busy[0] && busy[1], `${mutations.length} request(s): ${mutations.join(", ")}`);
    await page.unroute("**/api/cart/items/**");

    // 8. The interface waits for the server: a failed update changes nothing.
    await page.route("**/api/cart/items/**", (r) => r.fulfill(json(500, { error: { status: 500, message: "Internal server error" } })));
    await inc.click();
    await page.waitForSelector("#cart-status .notice--error");
    check(`${label}: a failed update leaves the quantity unchanged and says so`, (await qty.inputValue()) === "5" && (await statusText(page)).includes("wasn't changed"));
    await page.unroute("**/api/cart/items/**");

    // 9. 409 race: the server says the item became unavailable → the cart is refreshed.
    await page.route("**/api/cart/items/**", (r) => r.fulfill(json(409, { error: { status: 409, message: "Menu item is not available; its quantity can only be lowered" } })));
    await inc.click();
    await page.waitForSelector("#cart-status .notice--warning");
    await page.waitForSelector("#cart:not([aria-busy]) .cart-line");
    check(`${label}: a 409 explains and reloads the cart from the server`, (await statusText(page)).includes("can only be lowered or removed") && (await page.locator(".cart-line").count()) === 2);
    await page.unroute("**/api/cart/items/**");

    // 10. Remove an item.
    mutations = [];
    await page.getByRole("button", { name: `Remove ${cro.name} from your cart` }).click();
    await page.waitForFunction((sel) => !document.querySelector(sel), lineSel(cro.menuItemId));
    server = await serverCart(page);
    check(`${label}: Remove deletes the line on the server`, mutations.join() === `DELETE /api/cart/items/${cro.menuItemId}` && server.items.length === 1);
    check(`${label}: removal is announced and the summary updates`, (await statusText(page)).includes(`${cro.name} was removed`) && (await summaryState(page)).count === "5 items");
    check(`${label}: focus is not lost after removal`, await page.evaluate(() => document.activeElement && document.activeElement !== document.body));

    // 11. Quantity 0 removes the last item → empty state.
    await qty.fill("0");
    await qty.press("Enter");
    await page.getByRole("heading", { name: "Your cart is empty" }).waitFor();
    check(`${label}: typing 0 removes the item; the empty cart follows`, (await serverCart(page)).items.length === 0 && (await statusText(page)).includes(`${cap.name} was removed`));

    // 12. Clear cart with confirmation (cancel, then confirm).
    await addViaApi(page, cap.menuItemId, 2);
    await addViaApi(page, espresso.menuItemId, 1);
    await page.reload({ waitUntil: "networkidle" });
    mutations = [];
    await page.getByRole("button", { name: "Clear cart" }).click();
    const dialog = page.locator("#clear-dialog");
    check(`${label}: Clear cart asks for confirmation in a modal dialog`, (await dialog.isVisible()) && (await dialog.textContent()).includes("removes all 3 items") &&
        (await page.evaluate(() => document.activeElement?.textContent)) === "Keep my cart");
    await shot(page, `cart-clear-dialog-${label}`, false);
    await page.keyboard.press("Escape");
    check(`${label}: cancelling keeps the cart (no request)`, !(await dialog.isVisible()) && mutations.length === 0 && (await page.locator(".cart-line").count()) === 2);
    await page.getByRole("button", { name: "Clear cart" }).click();
    await page.getByRole("button", { name: "Keep my cart" }).click();
    check(`${label}: "Keep my cart" also cancels`, mutations.length === 0 && (await page.locator(".cart-line").count()) === 2);
    await page.getByRole("button", { name: "Clear cart" }).click();
    await dialog.getByRole("button", { name: "Clear cart" }).click();
    await page.getByRole("heading", { name: "Your cart is empty" }).waitFor();
    check(`${label}: confirming clears the cart on the server`, mutations.join() === "DELETE /api/cart" && (await serverCart(page)).items.length === 0);
    check(`${label}: clearing is announced`, (await statusText(page)).includes("Your cart has been cleared"));

    // 13. Unavailable items: real backend (H2) or a mocked cart.
    await addViaApi(page, coldBrew.menuItemId, 2);
    await addViaApi(page, espresso.menuItemId, 1);
    if (realUnavailable) setAvailable(coldBrew.name, false);
    else await page.route("**/api/cart", async (r) => {
        if (r.request().method() !== "GET") return r.continue();
        const live = await (await r.fetch()).json();
        live.data.items = live.data.items.map((i) => (i.menuItemId === coldBrew.menuItemId ? { ...i, orderable: false } : i));
        live.data.allItemsOrderable = false;
        live.data.subtotal = live.data.items.find((i) => i.orderable)?.lineTotal ?? "0.00";
        return r.fulfill({ response: await r.fetch(), json: live });
    });
    try {
        await page.reload({ waitUntil: "networkidle" });
        server = await serverCart(page);
        const cb = await lineState(page, coldBrew.menuItemId);
        summary = await summaryState(page);
        check(`${label}: unavailable line is clearly marked (${realUnavailable ? "real backend" : "mocked"})`,
            cb.status === "Unavailable" && cb.available === "false" && (await page.textContent(`${lineSel(coldBrew.menuItemId)} .cart-line__note`)).includes("can't be checked out"));
        check(`${label}: its quantity can't be raised`, await page.getByRole("button", { name: `Increase quantity of ${coldBrew.name}` }).isDisabled());
        check(`${label}: the subtotal excludes it (server's figure)`, summary.subtotal === money(server.subtotal) && server.subtotal === server.items.find((i) => i.menuItemId === espresso.menuItemId).lineTotal, `${summary.subtotal}`);
        check(`${label}: checkout is disabled and the reason names the item`, summary.checkoutTag === "BUTTON" && summary.checkoutDisabled && summary.reason.includes(coldBrew.name) && summary.reason.includes("Remove it"), summary.reason);
        check(`${label}: a warning explains unavailable items`, await page.getByText("Some items are no longer available", { exact: true }).isVisible());
        if (realUnavailable) {
            const refused = await page.evaluate(async () => { const { api } = await import("/js/layout.js"); try { await api.checkout("tok_visa", crypto.randomUUID()); return 0; } catch (e) { return e.status; } });
            check(`${label}: the server itself refuses checkout of this cart (409)`, refused === 409, String(refused));
        }
        await page.locator(lineSel(coldBrew.menuItemId)).scrollIntoViewIfNeeded();
        await shot(page, `cart-unavailable-${label}`);
        await page.getByRole("button", { name: `Decrease quantity of ${coldBrew.name}` }).click();
        await page.waitForFunction((sel) => document.querySelector(`${sel} .quantity__input`)?.value === "1", lineSel(coldBrew.menuItemId));
        check(`${label}: an unavailable line can still be lowered`, (await serverCart(page)).items.find((i) => i.menuItemId === coldBrew.menuItemId).quantity === 1);
        await page.getByRole("button", { name: `Remove ${coldBrew.name} from your cart` }).click();
        await page.waitForFunction((sel) => !document.querySelector(sel), lineSel(coldBrew.menuItemId));
        summary = await summaryState(page);
        check(`${label}: after removing it, checkout is available again`, summary.checkoutTag === "A" && summary.reason === null);
    } finally {
        if (realUnavailable) setAvailable(coldBrew.name, true);
        else await page.unroute("**/api/cart");
    }

    // 14. Checkout navigation (placeholder page until the checkout phase).
    await page.locator("#checkout-button").click();
    await page.waitForURL(`${BASE}/checkout.html`);
    check(`${label}: Go to checkout opens /checkout.html`, path(page) === "/checkout.html");

    // 15. Loading, errors and retry.
    let release;
    const gate = new Promise((resolve) => { release = resolve; });
    await page.route("**/api/cart", async (r) => { await gate; await r.continue(); });
    await page.goto(`${BASE}/cart.html`, { waitUntil: "domcontentloaded" });
    await page.waitForSelector("#cart .spinner");
    check(`${label}: loading indicator while the cart loads`, (await page.getAttribute("#cart", "aria-busy")) !== null && (await page.textContent('#cart [role="status"]')).includes("Loading your cart"));
    release();
    await page.waitForSelector(".cart-line");
    await page.unroute("**/api/cart");
    await page.route("**/api/cart", (r) => r.fulfill(json(500, { error: { status: 500, message: "Internal server error" } })));
    await page.reload({ waitUntil: "networkidle" });
    check(`${label}: server error shows an error state`, await page.getByRole("heading", { name: "We couldn't load your cart" }).isVisible());
    await shot(page, `cart-error-${label}`, false);
    await page.unroute("**/api/cart");
    await page.getByRole("button", { name: "Try again" }).click();
    await page.waitForSelector(".cart-line");
    check(`${label}: Try again recovers`, (await page.locator(".cart-line").count()) === 1);
    await page.route("**/api/cart", (r) => r.abort("internetdisconnected"));
    await page.reload({ waitUntil: "networkidle" });
    check(`${label}: network failure shows the offline state`, await page.getByRole("heading", { name: "We couldn't reach Muse Café" }).isVisible());
    await page.unroute("**/api/cart");

    // 16. Layout with a fuller cart.
    await page.reload({ waitUntil: "networkidle" });
    check(`${label}: no horizontal overflow at the end`, (await overflow(page)) === 0);

    const expected = /^error: Failed to load resource: (the server responded with a status of (409|500)\b|net::ERR_INTERNET_DISCONNECTED)/;
    const unexpected = consoleText.filter((t) => t.startsWith("pageerror") || (t.startsWith("error") && !expected.test(t)));
    check(`${label}: no JavaScript errors or unexpected console errors`, unexpected.length === 0, unexpected.join(" | "));
    await browser.close();
}

console.log(realUnavailable ? "Unavailable items: real backend via H2 (throwaway database)" : "Unavailable items: mocked (set H2_JAR and DB_URL for the real backend)");
await run("desktop", { viewport: { width: 1280, height: 900 } });
await run("tablet", { viewport: { width: 768, height: 1024 } });
await run("mobile", { ...devices["iPhone 13"] });

const failed = results.filter((r) => !r.ok);
console.log(`\n${results.length - failed.length}/${results.length} checks passed`);
if (failed.length) {
    console.log("FAILED:\n" + failed.map((f) => `  ${f.name} ${f.detail}`).join("\n"));
    process.exit(1);
}

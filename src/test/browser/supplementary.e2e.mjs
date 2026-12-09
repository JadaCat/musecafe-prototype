/**
 * Milestone 6 (final revision): the six supplementary end-to-end scenarios M-01 to M-06 from
 * docs/test-evidence/manual-test-checklist.md, executed step by step with Playwright in Chromium.
 * This is automated browser execution of the scripted procedures, not manual testing by a person.
 *
 *  M-01 Registration and login (TC-01, TC-02)      M-04 Declined payment and retry (TC-11)
 *  M-02 Session expiration (TC-03)                  M-05 Unknown payment outcome (TC-12)
 *  M-03 Successful checkout (TC-08, TC-09, TC-10)   M-06 Complete customer journey (TC-20)
 *
 * Like the scripts, the suite controls the application itself: it starts the packaged jar on its own throwaway
 * database (target/browser-tests-supplementary/, deleted first; never ./data) on port 18082 (SUPPLEMENTARY_PORT),
 * restarts it with a short session for M-02 and again with the normal session, and starts it on a fresh database
 * for M-06. One deviation from the written script: M-02 uses a 20-second session instead of 2 minutes, so the
 * wait is 23 seconds instead of 2.5 minutes; the behaviour checked is the same.
 *
 * Each step prints a STEP line (action, input, expected, observed, result). Screenshots are JPEG files named
 * M-0x-step-y-*.jpg in SCREENSHOT_DIR. With EVIDENCE_B64=1 each screenshot is also printed into the log in
 * base64 chunks so that the evidence can be read from the CI job log.
 *
 *   mvn -DskipTests package
 *   SCREENSHOT_DIR=target/browser-tests/shots node src/test/browser/supplementary.e2e.mjs   (or: tools/run-browser-tests.sh supplementary)
 */
import { createRequire } from "node:module";
import { spawn } from "node:child_process";
import { mkdirSync, rmSync, openSync, readFileSync } from "node:fs";
import { resolve } from "node:path";
import os from "node:os";

const require = createRequire(import.meta.url);
const { chromium } = require("playwright");

const PORT = Number(process.env.SUPPLEMENTARY_PORT ?? 18082);
const BASE = `http://localhost:${PORT}`;
const SHOTS = process.env.SCREENSHOT_DIR ?? "";
const B64 = process.env.EVIDENCE_B64 === "1";
const JAR = resolve("target/musecafe-prototype-0.1.0-SNAPSHOT.jar");
const DIR = resolve("target/browser-tests-supplementary");
const DB_URL = `jdbc:h2:file:${DIR}/musecafe`;
if (SHOTS) mkdirSync(SHOTS, { recursive: true });

const results = [];
const scenario = {};
let current = "";
function check(name, condition, detail = "") {
    results.push({ name, ok: Boolean(condition), detail, scenario: current });
    console.log(`${condition ? "PASS" : "FAIL"}  ${name}${detail ? `  (${detail})` : ""}`);
}
/** One scripted step: prints the record used in the evidence table. */
function step(id, action, input, expected, observed, ok) {
    check(`${id}: ${action}`, ok, observed);
    console.log(`STEP | ${id} | ${action} | input: ${input || "-"} | expected: ${expected} | observed: ${observed} | ${ok ? "PASS" : "FAIL"}`);
}
async function shot(page, name) {
    if (!SHOTS) return;
    const file = `${SHOTS}/${name}.jpg`;
    await page.screenshot({ path: file, type: "jpeg", quality: 60, fullPage: false });
    console.log(`SCREENSHOT | ${name}.jpg`);
    if (B64) {
        const data = readFileSync(file).toString("base64");
        for (let i = 0, n = 0; i < data.length; i += 3800, n++) console.log(`B64|${name}.jpg|${n}|${data.slice(i, i + 3800)}`);
        console.log(`B64END|${name}.jpg`);
    }
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const path = (page) => { const u = new URL(page.url()); return u.pathname + u.search; };
const text = async (page, sel) => ((await page.textContent(sel)) ?? "").trim();
const overflow = (page) => page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
const cents = (s) => Math.round(Number((String(s).match(/-?[\d,]*\.?\d+/) ?? ["NaN"])[0].replace(/,/g, "")) * 100);

let app = null;
async function startApp(tag, session = "PT30M") {
    const log = openSync(`${DIR}/app-${tag}.log`, "w");
    app = spawn("java", ["-jar", JAR, `--server.port=${PORT}`, `--spring.datasource.url=${DB_URL}`, `--musecafe.session.duration=${session}`],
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
        try { await fetch(`${BASE}/health`); await sleep(250); } catch { return; }
    }
}
process.on("exit", () => { if (app) app.kill("SIGKILL"); });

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
async function signIn(page, email, password) {
    await page.fill("#login-email", email);
    await page.fill("#login-password", password);
    await page.getByRole("button", { name: "Sign in", exact: true }).click();
}
async function register(page, first, last, email, password) {
    await page.getByRole("tab", { name: "Create account" }).click();
    await page.fill("#register-first-name", first);
    await page.fill("#register-last-name", last);
    await page.fill("#register-email", email);
    await page.fill("#register-password", password);
    await page.fill("#register-confirm-password", password);
    await page.getByRole("button", { name: "Create account" }).click();
}
const menuItem = (page, name) => page.locator(".menu-item").filter({ has: page.locator(".menu-item__name", { hasText: new RegExp(`^${name}$`) }) });
async function addItem(page, name) {
    await menuItem(page, name).getByRole("button", { name: /Add to cart/ }).click();
    await page.waitForFunction((n) => document.querySelector("#menu-cart-status")?.textContent.includes(`${n} was added`), name);
    return text(page, "#menu-cart-status");
}
const cartLines = (page) => page.locator(".cart-line").evaluateAll((ls) => ls.map((el) => ({
    name: el.querySelector(".cart-line__name").textContent.trim(),
    unit: el.querySelector('[data-field="unit-price"]').textContent.trim(),
    qty: el.querySelector(".quantity__input").value,
    total: el.querySelector('[data-field="line-total"]').textContent.trim(),
})));
const cartIdle = (page) => page.waitForFunction(() => !document.getElementById("cart")?.hasAttribute("aria-busy"));
const tableRows = (page, scope) => page.locator(`${scope} tbody tr`).evaluateAll((trs) => trs.map((tr) => [...tr.children].map((c) => c.textContent.trim())));
const historyRows = (page) => page.locator(".order-list--history .order-list__item").evaluateAll((lis) => lis.map((li) => ({
    number: li.querySelector(".order-list__number").textContent.trim(),
    total: li.querySelector('[data-field="total"]').textContent.trim(),
    status: li.querySelectorAll(".status")[0].textContent.trim(),
    payment: li.querySelectorAll(".status")[1].textContent.trim(),
    receipt: li.querySelector('[data-field="receipt"]').textContent.trim(),
    note: li.querySelector(".history-order__note")?.textContent.trim() ?? "",
})));
async function openCheckout(page) {
    await navTo(page, "Cart");
    await page.waitForURL(`${BASE}/cart.html`);
    await page.waitForSelector(".cart-line");
    await page.click("#checkout-button");
    await page.waitForURL(`${BASE}/checkout.html`);
    await page.waitForSelector("#place-order");
}
async function goOrders(page) {
    await navTo(page, "Orders");
    await page.waitForURL(`${BASE}/orders.html`);
    await page.waitForFunction(() => document.querySelector(".order-list--history") ||
        [...document.querySelectorAll("h2, h3")].some((h) => h.textContent.trim() === "No orders yet"));
}

rmSync(DIR, { recursive: true, force: true });
mkdirSync(DIR, { recursive: true });
const browser = await chromium.launch();
const problems = [];
const responses4xx = [];
const watch = (page) => {
    page.on("response", (res) => {
        if (res.status() >= 400) responses4xx.push(`${res.status()} ${res.request().method()} ${new URL(res.url()).pathname} during ${current || "set-up"}`);
    });
    page.on("pageerror", (e) => problems.push(`pageerror: ${e.message}`));
    // Chromium logs every non-2xx response as "Failed to load resource". The 4xx answers the scripted negative steps
    // expect (wrong password 401, duplicate e-mail 400, expired session 401) are listed separately below.
    page.on("console", (m) => { if (m.type() === "error" && !/^Failed to load resource: the server responded with a status of (400|401|404|409)\b/.test(m.text())) problems.push(`console: ${m.text()}`); });
};
const begin = (id, title) => { current = id; scenario[id] = { title, start: results.length }; console.log(`\n=== ${id} ${title} ===`); };

try {
    // ---------- Part A: start on a fresh test database ----------
    console.log("=== Set-up ===");
    console.log(`SETUP | date ${new Date().toISOString()} | browser Chromium ${browser.version()} (Playwright, headless) | OS ${os.type()} ${os.release()} | commit ${process.env.GITHUB_SHA?.slice(0, 7) ?? "local"} | database ${DB_URL} (throwaway) | port ${PORT}`);
    await startApp("part-a");
    let context = await browser.newContext({ viewport: { width: 1280, height: 800 } });
    let page = await context.newPage();
    watch(page);
    await page.goto(`${BASE}/`, { waitUntil: "networkidle" });
    await page.waitForSelector("#menu-preview .menu-preview__item");
    check("Set-up: the home page opens with three menu items", (await page.locator("#menu-preview .menu-preview__item").count()) === 3);

    // ---------- M-01 ----------
    begin("M-01", "Registration and login (TC-01, TC-02)");
    const stamp = Date.now();
    const email = `scenario-${stamp}@example.com`;
    const password = "coffee1234";
    await page.locator(".site-header").getByRole("link", { name: "Sign in" }).click();
    await page.waitForURL(/\/login\.html/);
    await page.getByRole("tab", { name: "Create account" }).click();
    await page.getByRole("button", { name: "Create account" }).click();
    const errors = await page.locator("#register-form .field__error:not([hidden])").allTextContents();
    const focused = await page.evaluate(() => document.activeElement?.id);
    step("M-01.1", "Create account with every field empty", "(all fields empty)", "an error on each required field; focus on the first field; no account",
        `${errors.length} field errors; focus on ${focused}; still on ${path(page)}`, errors.length >= 5 && focused === "register-first-name" && path(page).startsWith("/login.html"));
    await shot(page, "M-01-step-1-empty-form-errors");
    await register(page, "Casey", "Morgan", email, password);
    await page.waitForURL((u) => !u.pathname.startsWith("/login"));
    const landed = path(page);
    await page.waitForSelector(".site-nav__greeting");
    const autoGreeting = await text(page, ".site-nav__greeting");
    if (landed !== "/dashboard.html") {
        console.log(`DISCREPANCY | M-01.2 | script expects the dashboard after registration; the application returned to ${landed}, ` +
            "the page where Sign in was clicked (designed return-to-page behaviour, see TC-03). The dashboard was then opened from the header.");
        await navTo(page, "Dashboard");
        await page.waitForURL(`${BASE}/dashboard.html`);
    }
    await page.waitForSelector("#dashboard-title");
    const welcome = await text(page, "#dashboard-title");
    step("M-01.2", "Register with valid details", `Casey Morgan, ${email}, password ${password}`, "signed in automatically; \"Welcome back, Casey\" on the dashboard",
        `signed in automatically ("${autoGreeting}") and returned to ${landed}; dashboard shows "${welcome}"`, autoGreeting === "Hello, Casey Morgan" && welcome === "Welcome back, Casey");
    await signOut(page);
    const signedOut = await page.getByText("You have signed out of Muse Café.").isVisible();
    step("M-01.3", "Sign out", "", "\"You have signed out of Muse Café.\"", signedOut ? "notice shown" : "notice missing", signedOut);
    await signIn(page, email, "wrong-password");
    const loginAlert = page.locator("#login-form").getByText("We couldn't sign you in");
    await loginAlert.waitFor();
    const alertText = (await loginAlert.locator("xpath=..").innerText()).replace(/\n/g, " ");
    const pwEmpty = (await page.inputValue("#login-password")) === "";
    step("M-01.4", "Sign in with a wrong password", `${email} / wrong-password`, "\"That e-mail and password don't match an account…\"; password box emptied",
        `${alertText}; password box ${pwEmpty ? "empty" : "not empty"}`, /don't match an account/.test(alertText) && pwEmpty);
    await shot(page, "M-01-step-4-wrong-password");
    await signIn(page, email, password);
    await page.waitForURL(`${BASE}/dashboard.html`);
    const greeting = await text(page, ".site-nav__greeting");
    step("M-01.5", "Sign in with the correct password", `${email} / ${password}`, "dashboard; header \"Hello, Casey Morgan\"", `${path(page)}, "${greeting}"`,
        path(page) === "/dashboard.html" && greeting === "Hello, Casey Morgan");
    await signOut(page);
    await register(page, "Casey", "Morgan", email.toUpperCase(), password);
    await page.waitForFunction(() => /already exists/.test(document.querySelector("#register-email-error")?.textContent ?? ""));
    const dupText = await text(page, "#register-email-error");
    step("M-01.6", "Register the same e-mail again in capitals", email.toUpperCase(), "\"An account with this e-mail already exists…\"; no second account",
        `${dupText}; still on ${path(page)}`, /already exists/.test(dupText) && path(page).startsWith("/login.html"));
    await shot(page, "M-01-step-6-duplicate-email");

    // ---------- M-02 ----------
    begin("M-02", "Session expiration (TC-03)");
    await stopApp();
    await startApp("m02-short-session", "PT20S");
    console.log("NOTE | M-02 | application restarted on the same database with musecafe.session.duration=PT20S (script: PT2M)");
    await page.goto(`${BASE}/login.html`, { waitUntil: "networkidle" });
    await signIn(page, email, password);
    await page.waitForURL(`${BASE}/dashboard.html`);
    await goOrders(page);
    const noOrders = await page.getByRole("heading", { name: "No orders yet" }).isVisible();
    step("M-02.1", "After the restart, sign in and open Orders", `${email} (account kept from M-01)`, "order history opens (\"No orders yet\")",
        `${path(page)}, ${noOrders ? "\"No orders yet\"" : "other content"}`, path(page) === "/orders.html" && noOrders);
    const idleStart = Date.now();
    await sleep(23_000);
    step("M-02.2", "Leave the site untouched past the session lifetime", "wait 23 s (session 20 s)", "-", `idle ${((Date.now() - idleStart) / 1000).toFixed(0)} s, no sign-out`, true);
    await navTo(page, "Dashboard");
    await page.waitForURL(/\/login\.html/);
    const ended = await page.getByText("Your session has ended").isVisible();
    step("M-02.3", "Click Dashboard", "", "sign-in page with \"Your session has ended\"", `${path(page)}; notice ${ended ? "shown" : "missing"}`,
        ended && /expired=1/.test(path(page)));
    await shot(page, "M-02-step-3-session-ended");
    await signIn(page, email, password);
    await page.waitForURL(`${BASE}/dashboard.html`);
    step("M-02.4", "Sign in again", `${email} / ${password}`, "returns to the requested page", path(page), path(page) === "/dashboard.html");

    // Back to the normal session for M-03 to M-05, as the script says.
    await stopApp();
    await startApp("m03-m05");
    await page.goto(`${BASE}/login.html`, { waitUntil: "networkidle" });
    await signIn(page, email, password);
    await page.waitForURL(`${BASE}/dashboard.html`);

    // ---------- M-03 ----------
    begin("M-03", "Successful checkout (TC-08, TC-09, TC-10)");
    await navTo(page, "Cart");
    await page.waitForURL(`${BASE}/cart.html`);
    await page.getByRole("heading", { name: "Your cart is empty" }).waitFor();
    const disabled = await page.locator("#checkout-button").isDisabled();
    const reason = await text(page, "#checkout-reason");
    step("M-03.1", "Open the empty cart", "", "\"Your cart is empty\"; Go to checkout disabled with a reason", `disabled ${disabled}; reason "${reason}"`,
        disabled && reason.length > 0);
    await shot(page, "M-03-step-1-empty-cart");
    await navTo(page, "Menu");
    await page.waitForSelector(".menu-item");
    await addItem(page, "Espresso");
    await addItem(page, "Butter Croissant");
    await page.getByRole("link", { name: "View cart" }).click();
    await page.waitForURL(`${BASE}/cart.html`);
    await page.waitForSelector(".cart-line");
    let lines = await cartLines(page);
    let subtotal = await text(page, '[data-field="subtotal"]');
    const sum = lines.reduce((a, l) => a + cents(l.total), 0);
    step("M-03.2", "Add two different items and open the cart", "Espresso, Butter Croissant", "both listed with prices; subtotal = sum of line totals",
        `${lines.map((l) => `${l.name} ${l.qty}×${l.unit}=${l.total}`).join("; ")}; subtotal ${subtotal}`, lines.length === 2 && sum === cents(subtotal));
    await page.getByRole("button", { name: "Increase quantity of Espresso" }).click();
    await page.waitForFunction(() => [...document.querySelectorAll(".cart-line")].some((l) => l.textContent.includes("Espresso") && l.querySelector(".quantity__input").value === "2"));
    await cartIdle(page);
    lines = await cartLines(page);
    subtotal = await text(page, '[data-field="subtotal"]');
    await page.click("#checkout-button");
    await page.waitForURL(`${BASE}/checkout.html`);
    await page.waitForSelector("#place-order");
    const coRows = await tableRows(page, ".checkout-summary");
    const coTotal = await text(page, '[data-field="total"]');
    const sameItems = lines.every((l) => coRows.some((r) => r[0] === l.name && r[1] === l.qty));
    step("M-03.3", "Press + on Espresso, then Go to checkout", "Espresso quantity 1 → 2", "checkout lists the same items, quantities and total",
        `${coRows.map((r) => `${r[0]} ×${r[1]}`).join("; ")}; total ${coTotal} (cart ${subtotal})`, sameItems && coTotal === subtotal);
    const options = await page.locator('input[name="payment"], input[type="radio"]').evaluateAll((rs) => rs.map((r) => r.id));
    const notice = await page.locator("fieldset", { hasText: "Payments are simulated" }).innerText();
    const cardFields = await page.locator('input[autocomplete*="cc"], input[name*="card" i]').count();
    step("M-03.4", "Look at the Payment section", "", "three simulated options; no card-number field",
        `${options.join(", ")}; "Payments are simulated" notice ${/Payments are simulated/.test(notice) ? "shown" : "missing"}; card fields ${cardFields}`,
        ["payment-tok_visa", "payment-tok_decline", "payment-tok_error"].every((o) => options.includes(o)) && cardFields === 0);
    await shot(page, "M-03-step-4-payment-options");
    await page.check("#payment-tok_visa");
    await page.click("#place-order");
    await page.waitForURL(/\/order\.html\?id=/);
    await page.waitForSelector(".order__outcome");
    const m03 = { number: await text(page, '[data-field="order-number"]'), receipt: await text(page, '[data-field="receipt"]'), total: await text(page, '[data-field="total"]') };
    const m03Items = await tableRows(page, ".order__main");
    step("M-03.5", "Choose Approved payment and Place order once", "Approved payment (tok_visa)", "\"Thank you, your order is confirmed\" with order number, receipt, items and total",
        `"${await text(page, "h1")}"; ${m03.number}; receipt ${m03.receipt}; ${m03Items.length} item lines; total ${m03.total}`,
        (await text(page, "h1")) === "Thank you, your order is confirmed" && /^MC-ORD-/.test(m03.number) && /^MC-/.test(m03.receipt) && m03.total === coTotal);
    await shot(page, "M-03-step-5-confirmation");
    await goOrders(page);
    let rows = await historyRows(page);
    let r = rows.find((x) => x.number === m03.number);
    step("M-03.6", "Open Orders", "", "the same order as Paid / Completed with the same total and receipt",
        r ? `${r.number} ${r.status} / ${r.payment}, ${r.total}, ${r.receipt}` : "order not listed",
        !!r && r.status === "Paid" && r.payment === "Completed" && r.total === m03.total && r.receipt === m03.receipt);
    await shot(page, "M-03-step-6-order-history");

    // ---------- M-04 ----------
    begin("M-04", "Declined payment and retry (TC-11)");
    await navTo(page, "Menu");
    await page.waitForSelector(".menu-item");
    await addItem(page, "Cappuccino");
    await openCheckout(page);
    await page.check("#payment-tok_decline");
    await page.click("#place-order");
    await page.waitForURL(/\/order\.html\?id=/);
    await page.waitForSelector("#retry-payment");
    const m04number = await text(page, '[data-field="order-number"]');
    const m04receipt = await text(page, '[data-field="receipt"]');
    step("M-04.1", "Choose Declined payment and Place order", "Cappuccino ×1, Declined payment (tok_decline)", "\"Your payment was declined\"; order saved; receipt issued once paid; payment form shown",
        `"${await text(page, "h1")}"; ${m04number}; receipt field "${m04receipt}"; retry form ${await page.isVisible("#retry-payment") ? "shown" : "missing"}`,
        (await text(page, "h1")) === "Your payment was declined" && /^MC-ORD-/.test(m04number) && m04receipt === "Issued once the order is paid");
    await shot(page, "M-04-step-1-declined");
    await page.check("#retry-payment-tok_visa");
    await page.click("#retry-payment");
    await page.waitForFunction(() => document.querySelector("h1")?.textContent === "Thank you, your order is confirmed");
    const retryNumber = await text(page, '[data-field="order-number"]');
    const retryReceipt = await text(page, '[data-field="receipt"]');
    step("M-04.2", "Choose Approved payment and Try payment again", "Approved payment (tok_visa)", "order confirmed with the same order number and a receipt",
        `${retryNumber}; receipt ${retryReceipt}`, retryNumber === m04number && /^MC-/.test(retryReceipt));
    await shot(page, "M-04-step-2-retry-confirmed");
    await goOrders(page);
    rows = await historyRows(page);
    const m04rows = rows.filter((x) => x.number === m04number);
    step("M-04.3", "Open Orders", "", "only one order for this purchase, Paid", `${m04rows.length} row(s) for ${m04number}: ${m04rows.map((x) => x.status).join()}; ${rows.length} orders in total`,
        m04rows.length === 1 && m04rows[0].status === "Paid" && rows.length === 2);

    // ---------- M-05 ----------
    begin("M-05", "Unknown payment outcome (TC-12)");
    await navTo(page, "Menu");
    await page.waitForSelector(".menu-item");
    await addItem(page, "Flat White");
    await openCheckout(page);
    await page.check("#payment-tok_error");
    await page.click("#place-order");
    await page.waitForURL(/\/order\.html\?id=/);
    await page.waitForSelector(".order__outcome");
    const pendingNumber = await text(page, '[data-field="order-number"]');
    const outcome = (await page.locator(".order__outcome").innerText()).replace(/\n/g, " ");
    step("M-05.1", "Choose Unknown payment outcome and Place order", "Flat White ×1, Unknown payment outcome (tok_error)",
        "\"We're waiting to hear about your payment\"; do not pay twice; staff resolution not available in this prototype",
        `"${await text(page, "h1")}"; ${outcome}`, (await text(page, "h1")) === "We're waiting to hear about your payment" && /not pay twice|pay again/i.test(outcome) && /staff/i.test(outcome));
    await shot(page, "M-05-step-1-pending");
    const retryCount = await page.locator("#retry-payment").count();
    step("M-05.2", "Look for a way to pay again", "", "no payment form and no Try payment again", `retry controls ${retryCount}`, retryCount === 0);
    await page.click("#check-status");
    await page.waitForSelector(".order-details .status");
    await sleep(500);
    const pendingStatus = await text(page, ".order-details .status");
    step("M-05.3", "Click Check status again", "", "still shows the payment as pending", `status "${pendingStatus}"`, pendingStatus === "Payment pending");
    await goOrders(page);
    rows = await historyRows(page);
    r = rows.find((x) => x.number === pendingNumber);
    step("M-05.4", "Open Orders", "", "\"Payment pending\" with \"Please don't pay again\"", r ? `${r.status}; note "${r.note}"` : "order not listed",
        !!r && r.status === "Payment pending" && /don't pay again/.test(r.note));
    await shot(page, "M-05-step-4-orders-pending");
    await context.close();

    // ---------- M-06 ----------
    begin("M-06", "Complete customer journey (TC-20)");
    await stopApp();
    rmSync(DIR, { recursive: true, force: true });
    mkdirSync(DIR, { recursive: true });
    await startApp("m06-fresh");
    console.log("NOTE | M-06 | fresh database: application stopped, database folder deleted, application started again");
    context = await browser.newContext({ viewport: { width: 1280, height: 800 } });
    page = await context.newPage();
    watch(page);
    const email6 = `journey-${stamp}@example.com`;
    await page.goto(`${BASE}/`, { waitUntil: "networkidle" });
    await page.click("#hero-account");
    await page.waitForURL(/\/login\.html/);
    await register(page, "Jordan", "Lee", email6, password);
    await page.waitForURL(`${BASE}/dashboard.html`);
    await page.waitForSelector('[data-field="cart-empty"]');
    step("M-06.1", "Register a new account from the home page", `Jordan Lee, ${email6}`, "dashboard greets; empty cart; \"No orders yet\"",
        `"${await text(page, "#dashboard-title")}"; empty cart ${await page.isVisible('[data-field="cart-empty"]')}; no orders ${await page.getByRole("heading", { name: "No orders yet" }).isVisible()}`,
        (await text(page, "#dashboard-title")) === "Welcome back, Jordan" && (await page.getByRole("heading", { name: "No orders yet" }).isVisible()));
    await navTo(page, "Menu");
    await page.waitForSelector(".menu-item");
    await page.evaluate(() => { window.__noReload = true; });
    await page.locator("[data-filter]", { hasText: "Bakery" }).click();
    const onlyBakery = (await page.locator(".menu__category h2").allTextContents()).join();
    await page.locator('[data-filter="all"]').click();
    const allCats = (await page.locator(".menu__category h2").allTextContents()).length;
    const noReload = await page.evaluate(() => window.__noReload === true);
    const added = [];
    for (const item of ["Butter Croissant", "Cappuccino", "Avocado Toast"]) added.push(await addItem(page, item));
    step("M-06.2", "Filter by Bakery, then All items; add three items", "Butter Croissant, Cappuccino, Avocado Toast",
        "only Bakery, without reloading; then everything; each addition confirmed",
        `filter → ${onlyBakery}; all → ${allCats} categories; page not reloaded ${noReload}; last notice "${added[2]}"`,
        onlyBakery === "Bakery" && allCats === 4 && noReload && /You now have 3 items/.test(added[2]));
    await navTo(page, "Cart");
    await page.waitForURL(`${BASE}/cart.html`);
    await page.waitForSelector(".cart-line");
    const qty = page.locator(".cart-line", { hasText: "Cappuccino" }).locator(".quantity__input");
    await qty.fill("3");
    await qty.press("Enter");
    await page.waitForFunction(() => document.querySelector("#cart-status")?.textContent.includes("quantity updated to 3"));
    await cartIdle(page);
    const status6 = await text(page, "#cart-status");
    lines = await cartLines(page);
    const cap = lines.find((l) => l.name === "Cappuccino");
    step("M-06.3", "Type 3 in the Cappuccino quantity box and press Enter", "3", "quantity and totals update; change confirmed",
        `Cappuccino ${cap.qty} × ${cap.unit} = ${cap.total}; "${status6}"; subtotal ${await text(page, '[data-field="subtotal"]')}`, cap.qty === "3" && cents(cap.total) === 3 * cents(cap.unit));
    await shot(page, "M-06-step-3-cart-typed-quantity");
    await page.click("#checkout-button");
    await page.waitForURL(`${BASE}/checkout.html`);
    await page.waitForSelector("#place-order");
    await page.check("#payment-tok_visa");
    await page.click("#place-order");
    await page.waitForURL(/\/order\.html\?id=/);
    await page.waitForSelector(".order__outcome");
    const m06 = { number: await text(page, '[data-field="order-number"]'), receipt: await text(page, '[data-field="receipt"]'), total: await text(page, '[data-field="total"]') };
    const m06Items = await tableRows(page, ".order__main");
    step("M-06.4", "Go to checkout, Approved payment, Place order", "Approved payment (tok_visa)", "order number, receipt number, items and total",
        `${m06.number}; receipt ${m06.receipt}; ${m06Items.length} items; total ${m06.total}`, /^MC-ORD-/.test(m06.number) && /^MC-/.test(m06.receipt) && m06Items.length === 3);
    await goOrders(page);
    await page.getByRole("link", { name: `View order ${m06.number}` }).click();
    await page.waitForURL(/\/order\.html\?id=/);
    await page.waitForSelector('[data-field="receipt"]');
    const viewed = { number: await text(page, '[data-field="order-number"]'), receipt: await text(page, '[data-field="receipt"]'), total: await text(page, '[data-field="total"]') };
    step("M-06.5", "Open Orders, then View order", "", "the same order details and receipt", `${viewed.number}; ${viewed.receipt}; ${viewed.total}`,
        viewed.number === m06.number && viewed.receipt === m06.receipt && viewed.total === m06.total);
    await shot(page, "M-06-step-5-view-order");
    await navTo(page, "Dashboard");
    await page.waitForURL(`${BASE}/dashboard.html`);
    await page.waitForSelector(".order-list__item");
    const recent = page.locator(".order-list__item").first();
    const recentNumber = (await recent.locator(".order-list__number").textContent()).trim();
    const cartEmpty = await page.isVisible('[data-field="cart-empty"]');
    step("M-06.6", "Open Dashboard", "", "the order under Recent orders; the cart is empty", `recent ${recentNumber}; cart empty ${cartEmpty}`,
        recentNumber === m06.number && cartEmpty);
    await shot(page, "M-06-step-6-dashboard");
    await signOut(page);
    await signIn(page, email6, password);
    await page.waitForURL(`${BASE}/dashboard.html`);
    await goOrders(page);
    rows = await historyRows(page);
    r = rows.find((x) => x.number === m06.number);
    step("M-06.7", "Sign out, sign in again, open Orders", `${email6} / ${password}`, "the order is still there, unchanged",
        r ? `${r.number} ${r.status}, ${r.total}, ${r.receipt}` : "order missing", !!r && r.total === m06.total && r.receipt === m06.receipt && r.status === "Paid");
    await context.close();

    // Step 8: narrow window (phone size), steps 2–6 briefly.
    context = await browser.newContext({ viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true, deviceScaleFactor: 2 });
    page = await context.newPage();
    watch(page);
    const over = [];
    const note = async () => { const o = await overflow(page); if (o > 0) over.push(`${path(page)} ${o}px`); };
    await page.goto(`${BASE}/login.html`, { waitUntil: "networkidle" });
    await signIn(page, email6, password);
    await page.waitForURL(`${BASE}/dashboard.html`);
    await note();
    await navTo(page, "Menu");
    await page.waitForSelector(".menu-item");
    await page.locator("[data-filter]", { hasText: "Coffee" }).click();
    await note();
    await addItem(page, "Espresso");
    await navTo(page, "Cart");
    await page.waitForSelector(".cart-line");
    await note();
    await page.click("#checkout-button");
    await page.waitForSelector("#place-order");
    await note();
    await page.check("#payment-tok_visa");
    await page.click("#place-order");
    await page.waitForSelector(".order__outcome");
    await note();
    const mobileNumber = await text(page, '[data-field="order-number"]');
    await goOrders(page);
    await note();
    await shot(page, "M-06-step-8-phone-order-history");
    await navTo(page, "Dashboard");
    await page.waitForSelector(".order-list__item");
    await note();
    step("M-06.8", "Repeat steps 2–6 briefly at phone width", "390 × 844 viewport; Espresso, Approved payment",
        "everything usable; no sideways scrolling", `order ${mobileNumber} placed; horizontal overflow on ${over.length ? over.join(", ") : "no page"}`,
        /^MC-ORD-/.test(mobileNumber) && over.length === 0);
    await context.close();

    current = "";
    console.log(`HTTP 4xx responses seen: ${responses4xx.join(" | ") || "none"}`);
    check("No JavaScript errors or unexpected console errors", problems.length === 0, problems.join(" | "));
} catch (e) {
    check(`Scenario ${current || "set-up"} stopped with an error`, false, e.message.split("\n")[0]);
} finally {
    await browser.close();
    await stopApp();
}

console.log("\n=== Scenario summary ===");
for (const [id, s] of Object.entries(scenario)) {
    const mine = results.filter((x) => x.scenario === id);
    const ok = mine.length > 0 && mine.every((x) => x.ok);
    console.log(`SCENARIO | ${id} | ${s.title} | ${mine.filter((x) => x.ok).length}/${mine.length} steps | ${ok ? "PASS" : "FAIL"}`);
}
const failed = results.filter((x) => !x.ok);
console.log(`\n${results.length - failed.length}/${results.length} checks passed`);
process.exit(failed.length ? 1 : 0);

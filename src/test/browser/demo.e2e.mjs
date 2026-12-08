/**
 * Milestone 6 D2: the prototype demonstration, run exactly as scripted in docs/DELIVERABLE-5-PROTOTYPE-DEMO.md, in
 * real Chromium at a recording-friendly desktop size (1440x900). One screenshot per demonstration step.
 *
 *  Primary walkthrough (D1-D10): landing page · registration · sign in · dashboard · menu filter · add to cart ·
 *  quantity and totals · checkout with the approved simulated payment · confirmation and receipt · order history.
 *  Presentation checks (P-1 to P-5): footer label, no developer link in the footer, simulated-payment wording,
 *  prototype-scope wording, no milestone labels and no pickup promises on customer pages.
 *  Optional error scenarios (N1-N2, run after the walkthrough so they never interrupt it): wrong password;
 *  declined payment, then a successful retry on the same order.
 *
 * The full journey with API cross-checks at three screen sizes stays in journey.e2e.mjs; this suite does not repeat
 * those checks. Needs a running application on a throwaway database (never ./data) and Playwright with Chromium:
 *   BASE_URL=http://localhost:18080 SCREENSHOT_DIR=target/browser-tests/shots node src/test/browser/demo.e2e.mjs
 * (tools/run-browser-tests.sh demo does all of this.)
 */
import { createRequire } from "node:module";
import { mkdirSync } from "node:fs";

const require = createRequire(import.meta.url);
const { chromium } = require("playwright");

const BASE = (process.env.BASE_URL ?? "http://localhost:8080").replace(/\/$/, "");
const SHOTS = process.env.SCREENSHOT_DIR ?? "";
if (SHOTS) mkdirSync(SHOTS, { recursive: true });

const results = [];
function check(name, condition, detail = "") {
    results.push({ name, ok: Boolean(condition), detail });
    console.log(`${condition ? "PASS" : "FAIL"}  ${name}${detail ? `  (${detail})` : ""}`);
}
const shot = async (page, name) => { if (SHOTS) await page.screenshot({ path: `${SHOTS}/${name}.png`, fullPage: true }); };
const text = async (page, selector) => ((await page.textContent(selector)) ?? "").trim();
const pathOf = (page) => { const u = new URL(page.url()); return u.pathname + u.search; };

const FOOTER = "Muse Café · Academic Prototype";
const pagesChecked = [];
/** P-1, P-2 and "no development labels" on whatever page is open. */
async function presentationChecks(page, step) {
    await page.waitForSelector(".site-footer");
    const footer = await page.locator(".site-footer").innerText();
    const footerLinks = await page.locator(".site-footer a").evaluateAll((as) => as.map((a) => a.getAttribute("href")));
    const visible = await page.locator("body").innerText();
    const devWords = visible.match(/Milestone|Design system|\bF[1-6]\b|TODO|Lorem/g) ?? [];
    // P-5 (D3): no page may promise physical collection or staff fulfilment, in the text or the page description.
    const description = await page.evaluate(() => document.querySelector('meta[name="description"]')?.content ?? "");
    const pickup = `${visible} ${description}`.match(/(collect|pick ?up)[^.]{0,20}at the counter|at the counter to collect|skip the queue/gi) ?? [];
    pagesChecked.push(new URL(page.url()).pathname);
    check(`${step}: footer reads "${FOOTER}", no developer link, no milestone or development labels on the page`,
        footer.includes(FOOTER) && !footer.includes("Milestone") && !footerLinks.some((h) => h?.includes("styleguide")) && devWords.length === 0,
        devWords.join(", ") || footerLinks.join(" "));
    check(`${step}: no pickup or counter-collection promise in the page text or description (P-5)`, pickup.length === 0, pickup.join(" | "));
}
async function navTo(page, label) {
    await page.locator(".site-nav__link", { hasText: label }).click();
}
async function signOut(page) {
    await page.getByRole("button", { name: "Sign out" }).click();
    await page.waitForURL(/\/login\.html\?signedout=1$/);
}
const menuItem = (page, name) => page.locator(".menu-item").filter({ has: page.locator(".menu-item__name", { hasText: new RegExp(`^${name}$`) }) });
async function signIn(page, email, password) {
    await page.fill("#login-email", email);
    await page.fill("#login-password", password);
    await page.getByRole("button", { name: "Sign in", exact: true }).click();
}

const browser = await chromium.launch();
const context = await browser.newContext({ viewport: { width: 1440, height: 900 } });
const page = await context.newPage();
const problems = [];
page.on("pageerror", (e) => problems.push(`pageerror: ${e.message}`));
page.on("console", (m) => { if (m.type() === "error" && !/status of 401\b/.test(m.text())) problems.push(`console: ${m.text()}`); });

const stamp = Date.now();
const email = `demo-${stamp}@example.com`;
const password = "Demo-Pass-2026";
const started = Date.now();
const stepTimes = [];
const timed = async (label, fn) => { const t = Date.now(); await fn(); stepTimes.push(`${label} ${((Date.now() - t) / 1000).toFixed(1)}s`); };

console.log("=== Primary demonstration walkthrough (1440x900) ===");

await timed("D1", async () => {
    // D1. Landing page and navigation.
    await page.goto(`${BASE}/`, { waitUntil: "networkidle" });
    await page.waitForSelector("#menu-preview .menu-preview__item");
    const lead = await text(page, ".hero__lead");
    const steps = await page.locator(".steps li").allInnerTexts();
    const workspace = await page.locator(".feature", { hasText: "Creative workspace" }).innerText();
    const orderAhead = await page.locator(".feature", { hasText: "Order ahead" }).innerText();
    const landing = await page.locator("main").innerText();
    check("D1: landing page opens with the Muse Café hero, navigation and a 3-item live menu preview",
        (await page.title()).startsWith("Muse Café") && (await page.locator("#menu-preview .menu-preview__item").count()) === 3 &&
        (await page.locator(".site-nav__link", { hasText: "Menu" }).isVisible()));
    check("P-3: landing page says payments are simulated and no longer offers card payment",
        /payments are simulated and no card is charged/i.test(lead) && /simulated payment/i.test(orderAhead) &&
        steps.some((s) => /simulated payment/i.test(s) && /No card details are needed/i.test(s)) &&
        !/pay securely|with your card/i.test(landing), steps.join(" | "));
    check("P-4: landing page separates the café concept from the prototype (workspace booking, in-café pickup)",
        /Workspace booking isn't part of this online prototype/i.test(workspace) && steps.some((s) => /pickup isn't part of this prototype/i.test(s)));
    await presentationChecks(page, "D1 landing");
    await shot(page, "demo-01-landing");
});

await timed("D2", async () => {
    // D2. Registration.
    await page.click("#hero-account");
    await page.waitForURL(/\/login\.html/);
    const perks = await page.locator(".auth__perks").innerText();
    check("P-3: sign-in page describes the simulated payment instead of secure card payment",
        /simulated payment \(no card is charged\)/i.test(perks) && !/pay securely/i.test(perks), perks.replace(/\n/g, " | "));
    await presentationChecks(page, "D2 sign-in page");
    await page.getByRole("tab", { name: "Create account" }).click();
    await page.fill("#register-first-name", "Avery");
    await page.fill("#register-last-name", "Demo");
    await page.fill("#register-email", email);
    await page.fill("#register-password", password);
    await page.fill("#register-confirm-password", password);
    await shot(page, "demo-02-registration-form");
    await page.getByRole("button", { name: "Create account" }).click();
    await page.waitForURL(`${BASE}/dashboard.html`);
    check("D2: Create account registers the customer and opens the dashboard signed in",
        (await text(page, ".site-nav__greeting")) === "Hello, Avery Demo");
});

await timed("D3", async () => {
    // D3. Sign out, then sign in with the new account.
    await signOut(page);
    await presentationChecks(page, "D3 signed-out page");
    await signIn(page, email, password);
    await page.waitForURL(`${BASE}/dashboard.html`);
    check("D3: Sign out, then Sign in with the same e-mail and password, returns to the dashboard", pathOf(page) === "/dashboard.html");
});

await timed("D4", async () => {
    // D4. Dashboard.
    await page.waitForSelector('[data-field="cart-empty"]');
    check("D4: dashboard greets the customer by first name, shows the account e-mail, an empty cart and no orders",
        (await text(page, "#dashboard-title")) === "Welcome back, Avery" && (await text(page, '[data-field="email"]')) === email &&
        (await page.getByRole("heading", { name: "No orders yet" }).isVisible()));
    await presentationChecks(page, "D4 dashboard");
    await shot(page, "demo-03-dashboard");
});

await timed("D5", async () => {
    // D5. Menu: browse and filter.
    await navTo(page, "Menu");
    await page.waitForURL(`${BASE}/menu.html`);
    await page.waitForSelector(".menu-item");
    const categories = await page.locator(".menu__category h2").allTextContents();
    await page.locator("[data-filter]", { hasText: "Bakery" }).click();
    const filtered = await page.locator(".menu__category h2").allTextContents();
    const lead = await text(page, ".page-header__lead");
    check("P-5: the menu introduction states that collecting orders in the café isn't part of the prototype",
        /Collecting orders in the café isn't part of this prototype/.test(lead) && !/collect it at the counter/i.test(lead), lead);
    check("D5: the menu lists Coffee, Tea & Other Drinks, Bakery and Light Bites; the Bakery filter shows only Bakery",
        ["Coffee", "Tea & Other Drinks", "Bakery", "Light Bites"].every((c) => categories.includes(c)) && filtered.join() === "Bakery" &&
        pathOf(page).startsWith("/menu.html?category="), `${categories.join(", ")} -> ${filtered.join(", ")}`);
    await presentationChecks(page, "D5 menu");
    await shot(page, "demo-04-menu-bakery-filter");
});

await timed("D6", async () => {
    // D6. Add products to the cart.
    await menuItem(page, "Butter Croissant").getByRole("button", { name: /Add to cart/ }).click();
    await page.waitForFunction(() => document.querySelector("#menu-cart-status")?.textContent.includes("Butter Croissant was added"));
    await page.locator('[data-filter="all"]').click();
    await menuItem(page, "Cappuccino").getByRole("button", { name: /Add to cart/ }).click();
    await page.waitForFunction(() => document.querySelector("#menu-cart-status")?.textContent.includes("Cappuccino was added"));
    const status = await text(page, "#menu-cart-status");
    check("D6: Add to cart on Butter Croissant and Cappuccino confirms each item and the cart count", status.includes("You now have 2 items"), status);
    await shot(page, "demo-05-menu-added-to-cart");
});

await timed("D7", async () => {
    // D7. Cart: update a quantity and review the totals.
    await page.getByRole("link", { name: "View cart" }).click();
    await page.waitForURL(`${BASE}/cart.html`);
    await page.waitForSelector(".cart-line");
    await page.getByRole("button", { name: "Increase quantity of Cappuccino" }).click();
    await page.waitForFunction(() => [...document.querySelectorAll(".cart-line")].some((l) => l.textContent.includes("Cappuccino") && l.querySelector(".quantity__input")?.value === "2")
        && !document.getElementById("cart").hasAttribute("aria-busy"));
    await page.waitForFunction(() => document.querySelector('[data-field="subtotal"]')?.textContent === "$12.50");
    check("D7: + raises Cappuccino to 2; the cart shows 3 items and a $12.50 subtotal (2 x $4.50 + $3.50)",
        (await text(page, '[data-field="subtotal"]')) === "$12.50" && (await text(page, '[data-field="item-count"]')) === "3 items");
    await presentationChecks(page, "D7 cart");
    await shot(page, "demo-06-cart-quantity-and-total");
});

let orderNumber = "";
let receipt = "";
await timed("D8", async () => {
    // D8. Checkout with the approved simulated payment.
    await page.click("#checkout-button");
    await page.waitForURL(`${BASE}/checkout.html`);
    await page.waitForSelector("#place-order");
    const notice = await page.locator("fieldset", { hasText: "Payments are simulated" }).innerText();
    check("D8: checkout shows the $12.50 total, the simulated-payment notice and 'Approved payment' preselected",
        (await text(page, '[data-field="total"]')) === "$12.50" && /No card details are needed and no real money is charged/.test(notice) &&
        (await page.isChecked("#payment-tok_visa")) && (await page.locator('input[type="text"][autocomplete*="cc"], input[name*="card" i]').count()) === 0);
    await presentationChecks(page, "D8 checkout");
    await shot(page, "demo-07-checkout-simulated-payment");
    await page.click("#place-order");
    await page.waitForURL(/\/order\.html\?id=/);
    await page.waitForSelector(".order__outcome");
});

await timed("D9", async () => {
    // D9. Order confirmation and receipt.
    orderNumber = await text(page, '[data-field="order-number"]');
    receipt = await text(page, '[data-field="receipt"]');
    const notice = await page.locator(".order__outcome").innerText();
    check("P-5: the confirmation notice states that collection and staff preparation are outside the prototype",
        /Collecting orders in the café and staff preparation aren't part of this prototype/.test(notice) && !/at the counter/i.test(notice), notice.replace(/\n/g, " | "));
    check("D9: Place order confirms the order: heading, order number, receipt number, Paid status and $12.50 total",
        (await text(page, "h1")) === "Thank you, your order is confirmed" && orderNumber.length > 0 && receipt.length > 0 &&
        (await text(page, ".order-details .status")) === "Paid" && (await text(page, '[data-field="total"]')) === "$12.50",
        `${orderNumber} · ${receipt}`);
    await presentationChecks(page, "D9 confirmation");
    await shot(page, "demo-08-order-confirmation");
});

await timed("D10", async () => {
    // D10. Order history.
    await navTo(page, "Orders");
    await page.waitForURL(`${BASE}/orders.html`);
    await page.waitForSelector(".order-list--history");
    const row = page.locator(".order-list--history .order-list__item").first();
    check("D10: order history lists the same order with its total, Paid / Completed status and receipt",
        (await row.locator(".order-list__number").textContent()) === orderNumber && (await row.locator('[data-field="total"]').textContent()) === "$12.50" &&
        (await row.locator(".status").nth(0).textContent()) === "Paid" && (await row.locator(".status").nth(1).textContent()) === "Completed" &&
        (await row.locator('[data-field="receipt"]').textContent()) === receipt);
    await presentationChecks(page, "D10 order history");
    await shot(page, "demo-09-order-history");
});

const elapsed = ((Date.now() - started) / 1000).toFixed(1);
check("Walkthrough: no JavaScript errors or unexpected console errors", problems.length === 0, problems.join(" | "));
console.log(`Automated walkthrough time ${elapsed}s (machine speed, not presenter time): ${stepTimes.join(", ")}`);
console.log(`Presentation checks ran on: ${[...new Set(pagesChecked)].join(", ")}`);

console.log("\n=== Optional error-handling scenarios (separate from the walkthrough) ===");

// N1. Wrong password: inline error, no session.
await signOut(page);
await signIn(page, email, "not-the-password");
const alert = page.locator("#login-form").getByText("We couldn't sign you in");
await alert.waitFor();
const loginNotice = (await alert.locator("xpath=..").innerText()).replace(/\n/g, " ");
check("N1: a wrong password keeps the customer on the sign-in page with an error and no session",
    pathOf(page).startsWith("/login.html") && loginNotice.length > 0 && (await page.evaluate(() => sessionStorage.getItem("musecafe.session"))) === null,
    loginNotice);
await shot(page, "demo-10-optional-wrong-password");

// N2. Declined simulated payment, then a successful retry on the same order.
await signIn(page, email, password);
await page.waitForURL(`${BASE}/dashboard.html`);
await navTo(page, "Menu");
await page.waitForSelector(".menu-item");
await menuItem(page, "Espresso").getByRole("button", { name: /Add to cart/ }).click();
await page.waitForFunction(() => document.querySelector("#menu-cart-status")?.textContent.includes("was added"));
await page.getByRole("link", { name: "View cart" }).click();
await page.waitForSelector(".cart-line");
await page.click("#checkout-button");
await page.waitForSelector("#place-order");
await page.check("#payment-tok_decline");
await page.click("#place-order");
await page.waitForURL(/\/order\.html\?id=/);
await page.waitForSelector("#retry-payment");
const declinedUrl = page.url();
const declinedOutcome = await page.locator(".order__outcome").innerText();
check("N2: a declined simulated payment saves the order unpaid, explains nothing was charged and offers a retry",
    /nothing was charged/i.test(declinedOutcome) && (await page.locator("#retry-payment").isVisible()), declinedOutcome.split("\n")[0]);
await shot(page, "demo-11-optional-declined-payment");
await page.click("#retry-payment");
await page.waitForFunction(() => document.querySelector("h1")?.textContent === "Thank you, your order is confirmed", null, { timeout: 15000 });
check("N2: Try payment again with the approved option pays the same order (same page, no second order)",
    page.url() === declinedUrl && (await text(page, ".order-details .status")) === "Paid");
await shot(page, "demo-12-optional-retry-paid");

await browser.close();

const failed = results.filter((r) => !r.ok);
console.log(`\n${results.length - failed.length}/${results.length} checks passed`);
if (failed.length) {
    console.log("FAILED:\n" + failed.map((f) => `  ${f.name} ${f.detail}`).join("\n"));
    process.exit(1);
}

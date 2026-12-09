/**
 * Regression checks for defect DEF-M-01 (found in manual Safari testing by Jada Rivera, 8 Dec 2026): at narrow
 * widths the collapsed-menu button in the header was drawn as an empty circle in Safari, because the menu icon (an
 * SVG without a width or height) collapsed to nothing in WebKit.
 *
 * At phone width (390 x 844) on the home, sign-in and menu pages, in Chromium and, when it is installed, WebKit
 * (Safari's engine; Playwright's build, not Safari itself), the suite checks that:
 *   - the menu button is visible and its icon has a real size (at least 16 x 16 px) and is inside the button;
 *   - the button opens the menu (aria-expanded="true", the navigation links become visible) and the close icon has
 *     a real size too.
 * Control (WebKit only, not counted): the same page with the fix overridden (.icon { width: auto; height: auto })
 * to show whether the original defect reproduces in WebKit.
 *
 *   BASE_URL=http://localhost:18080 node src/test/browser/defm01.e2e.mjs   (or: tools/run-browser-tests.sh defm01)
 */
import { createRequire } from "node:module";

const require = createRequire(import.meta.url);
const { chromium, webkit } = require("playwright");

const BASE = (process.env.BASE_URL ?? "http://localhost:8080").replace(/\/$/, "");
const PAGES = ["/", "/login.html", "/menu.html"];
const SHOTS = process.env.SCREENSHOT_DIR ?? "";

let passed = 0;
let failed = 0;
function check(name, ok, detail = "") {
    if (ok) passed++; else failed++;
    console.log(`${ok ? "PASS" : "FAIL"}  ${name}${detail ? `  (${detail})` : ""}`);
}

const iconBox = (page) => page.evaluate(() => {
    const btn = document.querySelector(".nav-toggle");
    const svg = btn?.querySelector("svg");
    if (!btn || !svg) return null;
    const b = btn.getBoundingClientRect();
    const s = svg.getBoundingClientRect();
    return {
        w: Math.round(s.width * 10) / 10, h: Math.round(s.height * 10) / 10,
        inside: s.left >= b.left - 0.5 && s.right <= b.right + 0.5 && s.top >= b.top - 0.5 && s.bottom <= b.bottom + 0.5,
        visible: getComputedStyle(btn).display !== "none" && b.width > 0,
    };
});

async function engine(name, type) {
    let browser;
    try {
        browser = await type.launch();
    } catch (e) {
        console.log(`SKIP  ${name}: not installed (${e.message.split("\n")[0]})`);
        return false;
    }
    console.log(`=== ${name} ${browser.version()} ===`);
    const context = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2 });
    const page = await context.newPage();
    for (const path of PAGES) {
        await page.goto(BASE + path, { waitUntil: "networkidle" });
        await page.waitForSelector(".nav-toggle svg");
        const box = await iconBox(page);
        check(`${name} ${path}: menu button visible at 390 px`, box?.visible, JSON.stringify(box));
        check(`${name} ${path}: menu icon has a real size (>= 16 x 16 px) inside the button`, box && box.w >= 16 && box.h >= 16 && box.inside, box ? `${box.w} x ${box.h}` : "no icon");
        if (SHOTS && path === "/login.html") await page.screenshot({ path: `${SHOTS}/defm01-${name.toLowerCase()}-login-390.png`, clip: { x: 0, y: 0, width: 390, height: 120 } });
        await page.click(".nav-toggle");
        const expanded = await page.getAttribute(".nav-toggle", "aria-expanded");
        const linkVisible = await page.locator(".site-nav__link", { hasText: "Menu" }).isVisible();
        const closeBox = await iconBox(page);
        check(`${name} ${path}: the button opens the menu`, expanded === "true" && linkVisible, `aria-expanded=${expanded}, Menu link visible=${linkVisible}`);
        check(`${name} ${path}: close icon has a real size`, closeBox && closeBox.w >= 16 && closeBox.h >= 16, closeBox ? `${closeBox.w} x ${closeBox.h}` : "no icon");
    }
    if (name === "WebKit") {
        await page.goto(BASE + "/login.html", { waitUntil: "networkidle" });
        await page.addStyleTag({ content: ".icon { width: auto !important; height: auto !important; flex: initial !important; }" });
        const box = await iconBox(page);
        console.log(`CONTROL  WebKit with the fix overridden: menu icon ${box ? `${box.w} x ${box.h}` : "missing"} (original defect ${box && (box.w < 1 || box.h < 1) ? "reproduced" : "not reproduced"}; not counted)`);
    }
    await browser.close();
    return true;
}

await engine("Chromium", chromium);
const webkitRan = await engine("WebKit", webkit);
if (!webkitRan) console.log("NOTE  WebKit checks were skipped; install with: npx playwright install webkit");
console.log(`\n${passed}/${passed + failed} checks passed`);
process.exit(failed ? 1 : 0);

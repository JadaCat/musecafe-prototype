#!/usr/bin/env node
// Renders the Deliverable 5 user-journey diagrams (documentation only; not part of the application or the tests).
//
//   docs/diagrams/user-journey-map.html  ->  docs/diagrams/user-journey-map.png
//   docs/diagrams/user-journey-flow.mmd  ->  docs/diagrams/user-journey-flow.svg and .png
//
// Usage: node tools/render-journey-diagrams.mjs --mermaid <path to mermaid.min.js>
// Needs Playwright with Chromium (resolvable by require("playwright"), as for tools/run-browser-tests.sh) and a local
// copy of Mermaid 11 (e.g. `npm install mermaid@11.4.1` in a scratch folder; file node_modules/mermaid/dist/mermaid.min.js).
// PNGs are rendered at 2x for print quality.
import { createRequire } from "node:module";
import { readFileSync, writeFileSync, existsSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const require = createRequire(import.meta.url);
const { chromium } = require("playwright");

const root = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const dir = join(root, "docs", "diagrams");
const arg = process.argv.indexOf("--mermaid");
const mermaidJs = arg > 0 ? resolve(process.argv[arg + 1] ?? "") : "";
if (!mermaidJs || !existsSync(mermaidJs)) {
    console.error("Usage: node tools/render-journey-diagrams.mjs --mermaid <path to mermaid.min.js>");
    process.exit(2);
}

const browser = await chromium.launch();
try {
    const page = await browser.newPage({ deviceScaleFactor: 2, viewport: { width: 1700, height: 1000 } });

    // 1. Journey map (HTML table) -> PNG of the #map element.
    await page.goto(pathToFileURL(join(dir, "user-journey-map.html")).href);
    await page.locator("#map").screenshot({ path: join(dir, "user-journey-map.png") });
    console.log("wrote docs/diagrams/user-journey-map.png");

    // 2. Journey flow (Mermaid) -> SVG and PNG.
    const source = readFileSync(join(dir, "user-journey-flow.mmd"), "utf8");
    await page.setContent('<!doctype html><html><body style="margin:0;background:#fff"><div id="out" style="width:2200px;padding:16px;background:#fff"></div></body></html>');
    await page.addScriptTag({ path: mermaidJs });
    const svg = await page.evaluate(async (text) => {
        // eslint-disable-next-line no-undef
        mermaid.initialize({ startOnLoad: false, theme: "base", securityLevel: "strict",
            themeVariables: { fontFamily: "Segoe UI, Helvetica Neue, Arial, sans-serif", fontSize: "15px", lineColor: "#6b5f57" },
            flowchart: { htmlLabels: false, curve: "basis", nodeSpacing: 30, rankSpacing: 30 } });
        // eslint-disable-next-line no-undef
        const { svg } = await mermaid.render("journeyFlow", text);
        const out = document.getElementById("out");
        out.innerHTML = svg;
        // Render at the diagram's natural size rather than the container's width.
        const el = out.querySelector("svg");
        const box = el.viewBox.baseVal;
        el.removeAttribute("style");
        el.setAttribute("width", String(Math.ceil(box.width)));
        el.setAttribute("height", String(Math.ceil(box.height)));
        out.style.width = "auto";
        out.style.display = "inline-block";
        return out.innerHTML;
    }, source);
    writeFileSync(join(dir, "user-journey-flow.svg"), svg);
    console.log("wrote docs/diagrams/user-journey-flow.svg");
    await page.locator("#out").screenshot({ path: join(dir, "user-journey-flow.png") });
    console.log("wrote docs/diagrams/user-journey-flow.png");
} finally {
    await browser.close();
}

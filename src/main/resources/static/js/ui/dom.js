/**
 * Muse Café DOM helpers (Milestone 3, F1).
 *
 * h() builds elements safely: strings become text nodes, never HTML, so data from the API can be
 * rendered without escaping. Use it instead of innerHTML everywhere data is involved.
 */

const SVG_NS = "http://www.w3.org/2000/svg";

/**
 * @param {string} tag element name, optionally with classes: "div.card.card--accent"
 * @param {object|null} [props] attributes; "class", "text", "dataset", "style", "on<Event>" handlers,
 *        booleans set/omit the attribute, null/undefined/false are skipped
 * @param {...(Node|string|number|null|undefined|false|Array)} children
 */
export function h(tag, props, ...children) {
    const [name, ...classes] = tag.split(".");
    const el = name === "svg" || props?.svg ? document.createElementNS(SVG_NS, name) : document.createElement(name);
    if (classes.length) el.setAttribute("class", classes.join(" "));
    applyProps(el, props);
    append(el, children);
    return el;
}

function applyProps(el, props) {
    if (!props) return;
    for (const [key, value] of Object.entries(props)) {
        if (value === null || value === undefined || value === false || key === "svg") continue;
        if (key === "class") {
            el.setAttribute("class", [el.getAttribute("class"), value].filter(Boolean).join(" "));
        } else if (key === "text") {
            el.textContent = String(value);
        } else if (key === "dataset") {
            Object.assign(el.dataset, value);
        } else if (key === "style" && typeof value === "object") {
            Object.assign(el.style, value);
        } else if (key.startsWith("on") && typeof value === "function") {
            el.addEventListener(key.slice(2).toLowerCase(), value);
        } else if (value === true) {
            el.setAttribute(key, "");
        } else {
            el.setAttribute(key, String(value));
        }
    }
}

/** Appends children (flattening arrays, skipping empty values, turning strings into text). */
export function append(parent, children) {
    for (const child of children.flat(Infinity)) {
        if (child === null || child === undefined || child === false) continue;
        parent.append(child instanceof Node ? child : document.createTextNode(String(child)));
    }
    return parent;
}

/** Replaces all children of an element. */
export function replace(parent, ...children) {
    parent.replaceChildren();
    return append(parent, children);
}

/** Builds an inline SVG icon from trusted, hard-coded path data (never from API data). */
export function icon(paths, { label, className = "icon" } = {}) {
    const svg = document.createElementNS(SVG_NS, "svg");
    svg.setAttribute("viewBox", "0 0 24 24");
    svg.setAttribute("fill", "none");
    svg.setAttribute("stroke", "currentColor");
    svg.setAttribute("stroke-width", "1.6");
    svg.setAttribute("stroke-linecap", "round");
    svg.setAttribute("stroke-linejoin", "round");
    svg.setAttribute("class", className);
    if (label) {
        svg.setAttribute("role", "img");
        svg.setAttribute("aria-label", label);
    } else {
        svg.setAttribute("aria-hidden", "true");
        svg.setAttribute("focusable", "false");
    }
    for (const d of [].concat(paths)) {
        const path = document.createElementNS(SVG_NS, "path");
        path.setAttribute("d", d);
        svg.append(path);
    }
    return svg;
}

/** Hard-coded icon path data used across the site. */
export const ICONS = {
    cup: ["M4 9h13v5a5 5 0 0 1-5 5H9a5 5 0 0 1-5-5V9Z", "M17 11h1.5a2.5 2.5 0 0 1 0 5H17", "M8 3c0 1.5 1.5 1.5 1.5 3M12 3c0 1.5 1.5 1.5 1.5 3"],
    bag: ["M5 8h14l-1 12H6L5 8Z", "M9 8V6a3 3 0 0 1 6 0v2"],
    receipt: ["M6 3h12v18l-3-2-3 2-3-2-3 2V3Z", "M9 8h6M9 12h6M9 16h3"],
    desk: ["M3 10h18", "M5 10v10M19 10v10", "M8 10V5h8v5"],
    leaf: ["M5 19c0-8 5-13 14-14-1 9-6 14-14 14Z", "M5 19 13 11"],
    alert: ["M12 3 2 20h20L12 3Z", "M12 10v4M12 17h.01"],
    menu: ["M4 7h16M4 12h16M4 17h16"],
    close: ["M6 6l12 12M18 6 6 18"],
    sparkle: ["M12 3v4M12 17v4M3 12h4M17 12h4M6 6l2.5 2.5M15.5 15.5 18 18M6 18l2.5-2.5M15.5 8.5 18 6"],
};

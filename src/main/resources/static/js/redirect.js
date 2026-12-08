/**
 * Muse Café post-login redirect handling (Milestone 3, F2). Pure functions, safe to import in Node tests.
 *
 * The login page accepts ?next=<path> so a visitor sent away from a protected page returns there after
 * signing in. Only same-site paths are honoured, which prevents open redirects.
 */

export const DEFAULT_AFTER_LOGIN = "/dashboard.html";

const PROBE_ORIGIN = "https://musecafe.invalid";
const LOGIN_PATHS = new Set(["/login.html", "/login"]);

/**
 * Returns a safe same-site destination for `value`, or `fallback`.
 *
 * Rejected: anything that is not a string; absolute URLs ("https://…", "javascript:…"); protocol-relative
 * ("//evil.example") and backslash variants ("/\evil.example", which browsers treat as "//"); whitespace or
 * control characters; and the login page itself (it would loop).
 */
export function safeNext(value, fallback = DEFAULT_AFTER_LOGIN) {
    if (typeof value !== "string" || value.length === 0 || value.length > 2048) return fallback;
    if (!value.startsWith("/") || value.startsWith("//")) return fallback;
    // eslint-disable-next-line no-control-regex
    if (/[\\\s\u0000-\u001f\u007f]/.test(value)) return fallback;
    let url;
    try {
        url = new URL(value, PROBE_ORIGIN);
    } catch {
        return fallback;
    }
    if (url.origin !== PROBE_ORIGIN || LOGIN_PATHS.has(url.pathname)) return fallback;
    return url.pathname + url.search + url.hash;
}

/** Login page URL that returns to `next` afterwards (with optional extra flags such as expired=1). */
export function loginUrl(next, flags = {}) {
    const params = new URLSearchParams();
    const destination = safeNext(next, "");
    if (destination) params.set("next", destination);
    for (const [key, value] of Object.entries(flags)) params.set(key, String(value));
    const query = params.toString();
    return `/login.html${query ? `?${query}` : ""}`;
}

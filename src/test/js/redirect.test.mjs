// Safe post-login redirects (Milestone 3, F2). Run: node --test src/test/js/*.test.mjs
import { test } from "node:test";
import assert from "node:assert/strict";
import { DEFAULT_AFTER_LOGIN, loginUrl, safeNext } from "../../main/resources/static/js/redirect.js";

test("same-site paths are kept, with query and fragment", () => {
    assert.equal(safeNext("/cart.html"), "/cart.html");
    assert.equal(safeNext("/order.html?id=8ae49504-195d"), "/order.html?id=8ae49504-195d");
    assert.equal(safeNext("/orders.html#latest"), "/orders.html#latest");
    assert.equal(safeNext("/"), "/");
});

test("open-redirect attempts never leave the site", () => {
    const attacks = [
        "https://evil.example/", "http://evil.example", "//evil.example", "///evil.example", "/\\evil.example",
        "\\\\evil.example", "javascript:alert(1)", "JaVaScRiPt:alert(1)", "data:text/html,hi", "evil.example",
        " /cart.html", "/cart.html\n", "/\tevil", "/%0d%0aSet-Cookie:x", "", "   ",
    ];
    for (const value of attacks) {
        const result = safeNext(value);
        // Whatever comes back, a browser resolving it against our origin must stay on our origin.
        assert.equal(new URL(result, "https://musecafe.test/login.html").origin, "https://musecafe.test", `${JSON.stringify(value)} -> ${result}`);
        assert.ok(result.startsWith("/") && !result.startsWith("//"), `${JSON.stringify(value)} -> ${result}`);
    }
    for (const value of ["https://evil.example/", "//evil.example", "/\\evil.example", "javascript:alert(1)", "evil.example", " /cart.html", "/cart.html\n"]) {
        assert.equal(safeNext(value), DEFAULT_AFTER_LOGIN, JSON.stringify(value));
    }
});

test("an encoded CRLF stays an inert same-site path", () => {
    assert.equal(safeNext("/%0d%0aSet-Cookie:x"), "/%0d%0aSet-Cookie:x");
});

test("non-strings, oversized values and the login page itself are rejected", () => {
    for (const value of [null, undefined, 42, {}, ["/cart.html"], "/" + "a".repeat(2048), "/login.html", "/login.html?next=/cart.html", "/login"]) {
        assert.equal(safeNext(value), DEFAULT_AFTER_LOGIN, String(value).slice(0, 40));
    }
    assert.equal(safeNext("//evil.example", "/menu.html"), "/menu.html", "custom fallback");
});

test("dot segments are normalised and cannot leave the site", () => {
    assert.equal(safeNext("/../../cart.html"), "/cart.html");
    assert.equal(safeNext("/a/../orders.html"), "/orders.html");
});

test("loginUrl carries a safe next and flags, never an unsafe one", () => {
    assert.equal(loginUrl("/cart.html"), "/login.html?next=%2Fcart.html");
    assert.equal(loginUrl("/dashboard.html", { expired: 1 }), "/login.html?next=%2Fdashboard.html&expired=1");
    assert.equal(loginUrl("https://evil.example/"), "/login.html");
    assert.equal(loginUrl("/login.html?next=/cart.html"), "/login.html");
    assert.equal(loginUrl(undefined, { signedout: 1 }), "/login.html?signedout=1");
});

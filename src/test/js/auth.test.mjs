// Login and registration logic (Milestone 3, F2). Run: node --test src/test/js/*.test.mjs
import { test } from "node:test";
import assert from "node:assert/strict";
import {
    AuthFlowError, LIMITS, describeAuthError, loginNotice, registerAndSignIn, signIn, validateLogin, validateRegistration,
} from "../../main/resources/static/js/auth.js";
import { ApiError, createApiClient, createEndpoints } from "../../main/resources/static/js/api.js";
import { createSessionStore } from "../../main/resources/static/js/session.js";

const LOGIN = { token: "tok-SECRET-123", accountId: "a-1", roles: ["CUSTOMER"], expiresAt: "2026-11-24T10:00:00" };
const ME = { accountId: "a-1", customerId: "c-1", email: "fran@example.com", displayName: "Fran Frontend", roles: ["CUSTOMER"], active: true, customer: true };
const VALID_REGISTRATION = { firstName: " Fran ", lastName: "Frontend", email: " fran@example.com ", phoneNumber: "", password: "correct horse", confirmPassword: "correct horse" };

/** A fake backend behind the real API client, so the flows are tested end to end through api.js. */
function backend(routes) {
    const calls = [];
    const fetch = async (url, init) => {
        const key = `${init.method} ${url}`;
        calls.push({ key, init, body: init.body ? JSON.parse(init.body) : undefined });
        const route = routes[key];
        if (!route) return new Response(JSON.stringify({ error: { status: 404, message: "Not found" } }), { status: 404 });
        const { status = 200, body } = typeof route === "function" ? route(calls.at(-1)) : route;
        if (status === "network") throw new TypeError("Failed to fetch");
        return new Response(body === undefined ? "" : JSON.stringify(body), { status });
    };
    const session = createSessionStore(null);
    const unauthorized = [];
    const api = createEndpoints(createApiClient({ fetch, tokenStore: session, onUnauthorized: (e) => unauthorized.push(e) }));
    return { api, session, calls, unauthorized };
}

/* ---------- Login validation ---------- */

test("login validation: valid input passes and the e-mail is trimmed", () => {
    const { values, errors } = validateLogin({ email: "  fran@example.com ", password: " pass with spaces " });
    assert.deepEqual(errors, {});
    assert.equal(values.email, "fran@example.com");
    assert.equal(values.password, " pass with spaces ", "passwords are never trimmed");
});

test("login validation: missing and malformed fields", () => {
    assert.deepEqual(Object.keys(validateLogin({}).errors).sort(), ["email", "password"]);
    assert.match(validateLogin({ email: "not-an-email", password: "x" }).errors.email, /like name@example.com/);
    assert.match(validateLogin({ email: "a@b", password: "x" }).errors.email, /like name@example.com/);
    assert.match(validateLogin({ email: "   ", password: "x" }).errors.email, /Enter your e-mail/);
    assert.equal(validateLogin({ email: "a@b.co", password: "x" }).errors.password, undefined, "no length rule at sign-in");
    assert.match(validateLogin({ email: `${"a".repeat(320)}@b.co`, password: "x" }).errors.email, /at most 320/);
});

/* ---------- Registration validation ---------- */

test("registration validation: valid input passes, trimmed, without confirmPassword", () => {
    const { values, errors } = validateRegistration(VALID_REGISTRATION);
    assert.deepEqual(errors, {});
    assert.deepEqual(values, { firstName: "Fran", lastName: "Frontend", email: "fran@example.com", phoneNumber: "", password: "correct horse" });
});

test("registration validation: every required field is reported", () => {
    assert.deepEqual(Object.keys(validateRegistration({}).errors).sort(), ["confirmPassword", "email", "firstName", "lastName", "password"]);
});

test("registration validation: password rules", () => {
    const check = (password, confirmPassword = password) => validateRegistration({ ...VALID_REGISTRATION, password, confirmPassword }).errors;
    assert.match(check("short").password, /at least 8/);
    assert.match(check("        ").password, /only spaces/);
    assert.match(check("x".repeat(LIMITS.passwordMax + 1)).password, /at most 128/);
    assert.equal(check("exactly8").password, undefined);
    assert.match(check("correct horse", "correct horse!").confirmPassword, /don't match/);
    assert.match(check("correct horse", "").confirmPassword, /again/);
});

test("registration validation: names, e-mail and optional phone", () => {
    const check = (changes) => validateRegistration({ ...VALID_REGISTRATION, ...changes }).errors;
    assert.match(check({ firstName: "  " }).firstName, /first name/);
    assert.match(check({ lastName: "x".repeat(256) }).lastName, /at most 255/);
    assert.match(check({ email: "fran@" }).email, /like name@example.com/);
    assert.equal(check({ phoneNumber: "+1 (305) 555-0100" }).phoneNumber, undefined);
    assert.match(check({ phoneNumber: "call me" }).phoneNumber, /digits/);
    assert.match(check({ phoneNumber: "1".repeat(51) }).phoneNumber, /at most 50/);
});

/* ---------- Successful authentication ---------- */

test("signIn stores the session and the display name, and returns no token", async () => {
    const { api, session, calls } = backend({
        "POST /api/auth/login": { body: { data: LOGIN } },
        "GET /api/me": { body: { data: ME } },
    });
    const result = await signIn({ api, session }, "fran@example.com", "correct horse");
    assert.deepEqual(result, { displayName: "Fran Frontend", roles: ["CUSTOMER"], customer: true });
    assert.ok(!JSON.stringify(result).includes(LOGIN.token), "token is not returned to the page");
    assert.equal(session.getToken(), LOGIN.token);
    assert.equal(session.get().displayName, "Fran Frontend");
    assert.deepEqual(calls[0].body, { email: "fran@example.com", password: "correct horse" });
    assert.equal(calls[0].init.headers.Authorization, undefined, "login sends no token");
    assert.equal(calls[1].init.headers.Authorization, `Bearer ${LOGIN.token}`, "/me uses the new token");
    assert.ok(calls.every((c) => !c.key.includes(LOGIN.token)), "token never appears in a URL");
});

test("registerAndSignIn registers with the documented fields and signs in", async () => {
    const { api, session, calls } = backend({
        "POST /api/accounts": { status: 201, body: { data: { id: "a-1" } } },
        "POST /api/auth/login": { body: { data: LOGIN } },
        "GET /api/me": { body: { data: ME } },
    });
    const { values } = validateRegistration({ ...VALID_REGISTRATION, phoneNumber: " 305 555 0100 " });
    await registerAndSignIn({ api, session }, values);
    assert.deepEqual(calls.map((c) => c.key), ["POST /api/accounts", "POST /api/auth/login", "GET /api/me"]);
    assert.deepEqual(calls[0].body, { email: "fran@example.com", password: "correct horse", firstName: "Fran", lastName: "Frontend", phoneNumber: "305 555 0100" });
    assert.equal(session.isSignedIn(), true);
});

test("registration omits an empty phone number", async () => {
    const { api, session, calls } = backend({
        "POST /api/accounts": { status: 201, body: { data: { id: "a-1" } } },
        "POST /api/auth/login": { body: { data: LOGIN } },
        "GET /api/me": { body: { data: ME } },
    });
    await registerAndSignIn({ api, session }, validateRegistration(VALID_REGISTRATION).values);
    assert.equal("phoneNumber" in calls[0].body, false);
});

/* ---------- Failed login ---------- */

test("failed login: friendly message, nothing stored, no session-expired event", async () => {
    const { api, session, unauthorized } = backend({
        "POST /api/auth/login": { status: 401, body: { error: { status: 401, message: "Invalid email or password" } } },
    });
    await assert.rejects(signIn({ api, session }, "fran@example.com", "wrong"), (error) => {
        assert.ok(error instanceof AuthFlowError);
        assert.equal(error.status, 401);
        assert.match(error.message, /don't match an account/);
        assert.equal(error.field, null);
        return true;
    });
    assert.equal(session.isSignedIn(), false);
    assert.equal(unauthorized.length, 0);
});

test("failed login: network failure and server error messages", async () => {
    const network = backend({ "POST /api/auth/login": { status: "network" } });
    await assert.rejects(signIn(network, "a@b.co", "x"), (e) => e.status === 0 && /couldn't reach/.test(e.message));
    const server = backend({ "POST /api/auth/login": { status: 500, body: { error: { status: 500, message: "Internal server error" } } } });
    await assert.rejects(signIn(server, "a@b.co", "x"), (e) => e.status === 500 && /our side/.test(e.message));
});

test("a failure after login (GET /me) leaves no half-signed-in session", async () => {
    const { api, session } = backend({
        "POST /api/auth/login": { body: { data: LOGIN } },
        "GET /api/me": { status: 500, body: { error: { status: 500, message: "boom" } } },
    });
    await assert.rejects(signIn({ api, session }, "a@b.co", "x"), AuthFlowError);
    assert.equal(session.isSignedIn(), false);
});

test("an unexpected login response is rejected", async () => {
    const { api, session } = backend({ "POST /api/auth/login": { body: { data: { accountId: "a-1" } } } });
    await assert.rejects(signIn({ api, session }, "a@b.co", "x"), /unexpected/);
    assert.equal(session.isSignedIn(), false);
});

/* ---------- Duplicate registration ---------- */

test("duplicate registration is reported on the e-mail field, and no login is attempted", async () => {
    const { api, session, calls } = backend({
        "POST /api/accounts": { status: 400, body: { error: { status: 400, message: "An account with this e-mail already exists" } } },
    });
    await assert.rejects(registerAndSignIn({ api, session }, validateRegistration(VALID_REGISTRATION).values), (error) => {
        assert.equal(error.field, "email");
        assert.equal(error.status, 400);
        assert.match(error.message, /already exists/);
        assert.equal(error.accountCreated, false);
        return true;
    });
    assert.deepEqual(calls.map((c) => c.key), ["POST /api/accounts"]);
});

test("other registration errors show the server's message", async () => {
    const { api, session } = backend({ "POST /api/accounts": { status: 400, body: { error: { status: 400, message: "firstName is required" } } } });
    await assert.rejects(registerAndSignIn({ api, session }, validateRegistration(VALID_REGISTRATION).values), (e) => e.message === "firstName is required" && e.field === null);
});

test("account created but automatic sign-in fails: flagged so the form switches to sign-in", async () => {
    const { api, session } = backend({
        "POST /api/accounts": { status: 201, body: { data: { id: "a-1" } } },
        "POST /api/auth/login": { status: "network" },
    });
    await assert.rejects(registerAndSignIn({ api, session }, validateRegistration(VALID_REGISTRATION).values), (e) => e.accountCreated === true && /created/.test(e.message));
    assert.equal(session.isSignedIn(), false);
});

/* ---------- Session expiration ---------- */

test("session expiry: a 401 on an authenticated call clears the session and signals once", async () => {
    const { api, session, unauthorized } = backend({
        "POST /api/auth/login": { body: { data: LOGIN } },
        "GET /api/me": { body: { data: ME } },
        "GET /api/dashboard": { status: 401, body: { error: { status: 401, message: "Authentication required" } } },
    });
    await signIn({ api, session }, "a@b.co", "x");
    await assert.rejects(api.dashboard(), (e) => e instanceof ApiError && e.isUnauthorized);
    assert.equal(session.isSignedIn(), false);
    assert.equal(unauthorized.length, 1);
});

test("login page notices for expired sessions and sign-out", () => {
    assert.equal(loginNotice("?next=%2Fdashboard.html&expired=1").tone, "warning");
    assert.match(loginNotice(new URLSearchParams("expired=1")).title, /session has ended/);
    assert.equal(loginNotice("?signedout=1").tone, "success");
    assert.equal(loginNotice("?next=/cart.html"), null);
    assert.equal(loginNotice(""), null);
});

test("describeAuthError keeps unknown messages and status", () => {
    assert.deepEqual(describeAuthError(new ApiError(409, "Conflict here"), "login"), { message: "Conflict here", field: null, status: 409 });
    assert.equal(describeAuthError(undefined).message, "Something went wrong. Please try again.");
});

/**
 * Login and registration page (Milestone 3, F2).
 *
 * Validation, the API flows and the messages live in ../auth.js (unit-tested); this module only wires them
 * to the two forms in login.html: tabs, password visibility, error display, busy state and the redirect.
 */
import { initLayout, api } from "../layout.js";
import { session } from "../session.js";
import { safeNext } from "../redirect.js";
import { AuthFlowError, loginNotice, registerAndSignIn, signIn, validateLogin, validateRegistration } from "../auth.js";
import { h, replace } from "../ui/dom.js";
import { notice, withBusy } from "../ui/components.js";

const params = new URLSearchParams(location.search);
const destination = safeNext(params.get("next"));

// Already signed in: there is nothing to do here.
if (session.isSignedIn() && params.get("expired") !== "1") {
    location.replace(destination);
} else if (initLayout()) {
    setUpPage();
}

function setUpPage() {
    const shown = loginNotice(params);
    if (shown) {
        replace(document.getElementById("login-notice"), notice(shown.message, { tone: shown.tone, title: shown.title }));
    }

    const tabs = setUpTabs();
    document.querySelectorAll("[data-password-toggle]").forEach(setUpPasswordToggle);

    setUpForm(document.getElementById("login-form"), {
        validate: validateLogin,
        submit: (values) => signIn({ api, session }, values.email, values.password),
    });
    setUpForm(document.getElementById("register-form"), {
        validate: validateRegistration,
        submit: (values) => registerAndSignIn({ api, session }, values),
        onAccountCreated: (values, error) => {
            tabs.select("login", { focusTab: false });
            const loginForm = document.getElementById("login-form");
            loginForm.elements.email.value = values.email;
            showAlert(loginForm, notice(error.message, { tone: "info", title: "Account created" }));
            loginForm.elements.password.focus();
        },
    });
}

/* ---------- Tabs (WAI-ARIA tabs pattern: arrow keys, Home/End, roving tabindex) ---------- */

function setUpTabs() {
    const tabList = document.querySelector('[role="tablist"]');
    const tabs = [...tabList.querySelectorAll('[role="tab"]')];
    const name = (tab) => tab.id.replace(/^tab-/, "");

    function select(which, { focusTab = true } = {}) {
        for (const tab of tabs) {
            const active = name(tab) === which;
            tab.setAttribute("aria-selected", String(active));
            tab.tabIndex = active ? 0 : -1;
            document.getElementById(tab.getAttribute("aria-controls")).hidden = !active;
            if (active && focusTab) tab.focus();
        }
        const title = document.getElementById("auth-title");
        title.textContent = which === "register" ? "Create your account" : "Welcome back";
        document.title = `${which === "register" ? "Create an account" : "Sign in"} — Muse Café`;
        // Keep ?next=… and flags; only the fragment changes (it never holds anything sensitive).
        history.replaceState(null, "", `${location.pathname}${location.search}${which === "register" ? "#register" : ""}`);
    }

    tabs.forEach((tab, index) => {
        tab.addEventListener("click", () => select(name(tab)));
        tab.addEventListener("keydown", (event) => {
            const moves = { ArrowRight: index + 1, ArrowLeft: index - 1, Home: 0, End: tabs.length - 1 };
            if (!(event.key in moves)) return;
            event.preventDefault();
            select(name(tabs[(moves[event.key] + tabs.length) % tabs.length]));
        });
    });
    document.querySelectorAll("[data-switch-tab]").forEach((link) =>
        link.addEventListener("click", (event) => {
            event.preventDefault();
            const which = link.dataset.switchTab;
            select(which, { focusTab: false });
            document.querySelector(`#panel-${which} input`)?.focus();
        }),
    );

    select(location.hash === "#register" ? "register" : "login", { focusTab: false });
    return { select };
}

/* ---------- Password visibility ---------- */

function setUpPasswordToggle(toggle) {
    const input = document.getElementById(toggle.dataset.passwordToggle);
    const label = input.labels?.[0]?.textContent?.trim().toLowerCase() || "password";
    const sync = () => {
        const visible = input.type === "text";
        toggle.textContent = visible ? "Hide" : "Show";
        toggle.setAttribute("aria-pressed", String(visible));
        toggle.setAttribute("aria-label", `${visible ? "Hide" : "Show"} ${label}`);
    };
    toggle.addEventListener("click", () => {
        input.type = input.type === "password" ? "text" : "password";
        sync();
        input.focus();
    });
    sync();
}

/* ---------- Forms ---------- */

function fieldError(input) {
    return document.getElementById(`${input.id}-error`);
}

function setFieldError(input, message) {
    const error = fieldError(input);
    if (message) {
        input.setAttribute("aria-invalid", "true");
        if (error) {
            error.textContent = message;
            error.hidden = false;
        }
    } else {
        input.removeAttribute("aria-invalid");
        if (error) {
            error.textContent = "";
            error.hidden = true;
        }
    }
}

function showAlert(form, content) {
    const region = form.querySelector("[data-form-alert]");
    if (content) replace(region, content);
    else region.replaceChildren();
    return region;
}

function showErrors(form, errors) {
    const entries = Object.entries(errors);
    for (const input of form.querySelectorAll("input")) setFieldError(input, errors[input.name]);
    if (entries.length === 0) {
        showAlert(form, null);
        return;
    }
    const summary = h(
        "div.notice.notice--error",
        { role: "alert" },
        h(
            "div.notice__body",
            null,
            h("strong.notice__title", { text: entries.length === 1 ? "Please fix this:" : `Please fix these ${entries.length} things:` }),
            h(
                "ul.error-list",
                null,
                entries.map(([name, message]) => {
                    const input = form.elements[name];
                    return h("li", null, h("a", { href: `#${input?.id ?? ""}`, text: message, onClick: (event) => { event.preventDefault(); input?.focus(); } }));
                }),
            ),
        ),
    );
    showAlert(form, summary);
    form.elements[entries[0][0]]?.focus();
}

function setUpForm(form, { validate, submit, onAccountCreated }) {
    const submitButton = form.querySelector('button[type="submit"]');
    let inFlight = false;

    // Clear a field's error as soon as the visitor edits it.
    form.addEventListener("input", (event) => {
        if (event.target.matches?.('input[aria-invalid="true"]')) setFieldError(event.target, null);
    });

    form.addEventListener("submit", async (event) => {
        event.preventDefault();
        if (inFlight) return; // a second Enter or click while a request is running does nothing

        const raw = Object.fromEntries(new FormData(form));
        const { values, errors } = validate(raw);
        showErrors(form, errors);
        if (Object.keys(errors).length > 0) return;

        inFlight = true;
        form.setAttribute("aria-busy", "true");
        const label = submitButton.textContent;
        submitButton.textContent = form.id === "register-form" ? "Creating your account…" : "Signing in…";
        try {
            await withBusy(submitButton, () => submit(values));
            submitButton.textContent = "Redirecting…";
            submitButton.disabled = true;
            location.replace(destination);
        } catch (error) {
            submitButton.textContent = label;
            handleFailure(form, values, error, onAccountCreated);
        } finally {
            inFlight = false;
            form.removeAttribute("aria-busy");
        }
    });
}

function handleFailure(form, values, error, onAccountCreated) {
    if (error instanceof AuthFlowError && error.accountCreated && onAccountCreated) {
        showAlert(form, null);
        onAccountCreated(values, error);
        return;
    }
    const message = error?.message || "Something went wrong. Please try again.";
    const input = error?.field ? form.elements[error.field] : null;
    if (input) {
        showErrors(form, { [error.field]: message });
        return;
    }
    const title = form.id === "register-form" ? "We couldn't create your account" : "We couldn't sign you in";
    showAlert(form, notice(message, { tone: "error", title })).focus();
    if (form.id === "login-form") {
        form.elements.password.value = "";
    }
}

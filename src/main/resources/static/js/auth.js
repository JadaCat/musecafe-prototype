/**
 * Muse Café authentication logic (Milestone 3, F2): form validation, the sign-in and registration flows and
 * the messages shown on the login page. No DOM access, so it is unit-tested in Node; pages/login.js wires it
 * to the forms.
 *
 * Server rules (docs/API-REFERENCE.md, AccountServiceImpl): e-mail and password must be non-blank, names are
 * required, the e-mail must be unused (compared trimmed and lower-cased). Column limits: e-mail 320, names
 * 255, phone 50. The format and password-length rules below are the website's own, stricter, checks.
 */

export const LIMITS = Object.freeze({ email: 320, name: 255, phone: 50, passwordMin: 8, passwordMax: 128 });

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const PHONE_PATTERN = /^\+?[0-9 ().-]{7,}$/;

const trim = (value) => (typeof value === "string" ? value.trim() : "");

function checkEmail(email) {
    if (!email) return "Enter your e-mail address.";
    if (email.length > LIMITS.email) return `E-mail must be at most ${LIMITS.email} characters.`;
    if (!EMAIL_PATTERN.test(email)) return "Enter an e-mail address like name@example.com.";
    return null;
}

/**
 * Validates the sign-in form. Only presence and e-mail shape are checked: existing passwords are never held
 * to the registration length rule.
 * @returns {{values: {email: string, password: string}, errors: Record<string, string>}}
 */
export function validateLogin(input = {}) {
    const values = { email: trim(input.email), password: typeof input.password === "string" ? input.password : "" };
    const errors = {};
    const emailError = checkEmail(values.email);
    if (emailError) errors.email = emailError;
    if (!values.password) errors.password = "Enter your password.";
    return { values, errors };
}

/**
 * Validates the registration form.
 * @returns {{values: {firstName, lastName, email, phoneNumber, password}, errors: Record<string, string>}}
 */
export function validateRegistration(input = {}) {
    const password = typeof input.password === "string" ? input.password : "";
    const confirm = typeof input.confirmPassword === "string" ? input.confirmPassword : "";
    const values = {
        firstName: trim(input.firstName),
        lastName: trim(input.lastName),
        email: trim(input.email),
        phoneNumber: trim(input.phoneNumber),
        password,
    };
    const errors = {};
    if (!values.firstName) errors.firstName = "Enter your first name.";
    else if (values.firstName.length > LIMITS.name) errors.firstName = `First name must be at most ${LIMITS.name} characters.`;
    if (!values.lastName) errors.lastName = "Enter your last name.";
    else if (values.lastName.length > LIMITS.name) errors.lastName = `Last name must be at most ${LIMITS.name} characters.`;
    const emailError = checkEmail(values.email);
    if (emailError) errors.email = emailError;
    if (values.phoneNumber) {
        if (values.phoneNumber.length > LIMITS.phone) errors.phoneNumber = `Phone number must be at most ${LIMITS.phone} characters.`;
        else if (!PHONE_PATTERN.test(values.phoneNumber)) errors.phoneNumber = "Enter a phone number using digits, spaces, +, - or brackets.";
    }
    if (!password) errors.password = "Choose a password.";
    else if (password.trim().length === 0) errors.password = "Password can't be only spaces.";
    else if (password.length < LIMITS.passwordMin) errors.password = `Use at least ${LIMITS.passwordMin} characters.`;
    else if (password.length > LIMITS.passwordMax) errors.password = `Use at most ${LIMITS.passwordMax} characters.`;
    if (!confirm) errors.confirmPassword = "Enter your password again.";
    else if (confirm !== password) errors.confirmPassword = "Passwords don't match.";
    return { values, errors };
}

/** Thrown by the flows below; `field` names the form field the message belongs to, when there is one. */
export class AuthFlowError extends Error {
    constructor(message, { status = 0, field = null, accountCreated = false, cause } = {}) {
        super(message, cause === undefined ? undefined : { cause });
        this.name = "AuthFlowError";
        this.status = status;
        this.field = field;
        this.accountCreated = accountCreated;
    }
}

const DUPLICATE_EMAIL = /already exists/i;

/** Turns an ApiError from login or registration into what the form should show. */
export function describeAuthError(error, mode = "login") {
    const status = typeof error?.status === "number" ? error.status : 0;
    const message = error?.message || "Something went wrong. Please try again.";
    if (status === 0) return { message, field: null, status };
    if (mode === "register" && status === 400 && DUPLICATE_EMAIL.test(message)) {
        return { message: "An account with this e-mail already exists. Sign in instead, or use another e-mail.", field: "email", status };
    }
    if (mode === "login" && status === 401) {
        return { message: "That e-mail and password don't match an account. Check them and try again.", field: null, status };
    }
    if (status >= 500) return { message: "Something went wrong on our side. Please try again in a moment.", field: null, status };
    return { message, field: null, status };
}

/**
 * Signs in: POST /api/auth/login, stores the session, then GET /api/me for the display name.
 * The token is kept only in the session store; it is never returned, logged or put in a URL.
 * @returns {Promise<{displayName: string, roles: string[], customer: boolean}>}
 */
export async function signIn({ api, session }, email, password) {
    let login;
    try {
        login = await api.login(email, password);
    } catch (error) {
        const { message, field, status } = describeAuthError(error, "login");
        throw new AuthFlowError(message, { status, field, cause: error });
    }
    if (!login || typeof login.token !== "string" || !login.token) {
        throw new AuthFlowError("Muse Café sent an unexpected sign-in response. Please try again.");
    }
    session.save({ token: login.token, accountId: login.accountId, roles: login.roles ?? [], expiresAt: login.expiresAt ?? null });
    try {
        const me = await api.me();
        session.update({ displayName: me?.displayName ?? "", customer: Boolean(me?.customer) });
        return { displayName: me?.displayName ?? "", roles: login.roles ?? [], customer: Boolean(me?.customer) };
    } catch (error) {
        session.clear();
        const { message, status } = describeAuthError(error, "me");
        throw new AuthFlowError(message, { status, cause: error });
    }
}

/**
 * Registers (POST /api/accounts) and then signs in with the same credentials. If the account was created but
 * the automatic sign-in fails, the error has accountCreated=true so the form can switch to sign-in.
 */
export async function registerAndSignIn(deps, values) {
    const { firstName, lastName, email, phoneNumber, password } = values;
    try {
        await deps.api.register({ email, password, firstName, lastName, ...(phoneNumber ? { phoneNumber } : {}) });
    } catch (error) {
        const { message, field, status } = describeAuthError(error, "register");
        throw new AuthFlowError(message, { status, field, cause: error });
    }
    try {
        return await signIn(deps, email, password);
    } catch (error) {
        throw new AuthFlowError("Your account was created, but we couldn't sign you in automatically. Please sign in.", {
            status: error.status ?? 0,
            accountCreated: true,
            cause: error,
        });
    }
}

/** Notice for the top of the login page, from its query string (expired=1, signedout=1). */
export function loginNotice(search) {
    const params = search instanceof URLSearchParams ? search : new URLSearchParams(search ?? "");
    if (params.get("expired") === "1") {
        return { tone: "warning", title: "Your session has ended", message: "For your security you were signed out. Please sign in again to continue." };
    }
    if (params.get("signedout") === "1") {
        return { tone: "success", title: "Signed out", message: "You have signed out of Muse Café." };
    }
    return null;
}

/**
 * Muse Café browser session (Milestone 3, F1).
 *
 * Stores the bearer token from POST /api/auth/login in sessionStorage (cleared when the tab closes,
 * matching the backend's short-lived in-memory sessions). Falls back to memory when storage is
 * unavailable (private mode, blocked site data). Never throws.
 */

const KEY = "musecafe.session";

function storage() {
    try {
        const store = globalThis.sessionStorage;
        if (!store) return null;
        const probe = "__musecafe_probe__";
        store.setItem(probe, probe);
        store.removeItem(probe);
        return store;
    } catch {
        return null;
    }
}

/** Creates a session store over a Storage-like object (null = memory only). */
export function createSessionStore(store = storage()) {
    let memory = null;

    function read() {
        if (store) {
            try {
                const raw = store.getItem(KEY);
                return raw ? JSON.parse(raw) : null;
            } catch {
                return null;
            }
        }
        return memory;
    }

    function write(value) {
        memory = value;
        if (!store) return;
        try {
            if (value === null) store.removeItem(KEY);
            else store.setItem(KEY, JSON.stringify(value));
        } catch {
            /* memory copy still holds it */
        }
    }

    return {
        /** @returns {{token: string, accountId: number, roles: string[], expiresAt: string, displayName?: string}|null} */
        get: () => read(),
        getToken: () => read()?.token ?? null,
        isSignedIn: () => Boolean(read()?.token),
        /** Saves the data of a successful POST /api/auth/login, plus optional extras such as displayName. */
        save: (login, extras = {}) => write({ ...login, ...extras }),
        update: (changes) => {
            const current = read();
            if (current) write({ ...current, ...changes });
        },
        clear: () => write(null),
    };
}

export const session = createSessionStore();

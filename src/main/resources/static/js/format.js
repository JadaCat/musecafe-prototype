/**
 * Muse Café display formatting (Milestone 3, F1). Pure functions, safe to import in Node tests.
 */

/**
 * Formats the backend's two-decimal money string ("4.50") as "$4.50" without floating-point maths.
 * Numbers are accepted too, but the API always sends strings.
 */
export function formatMoney(amount) {
    if (amount === null || amount === undefined || amount === "") return "—";
    const text = String(amount).trim();
    const match = /^(-)?(\d+)(?:\.(\d{1,2}))?$/.exec(text);
    if (!match) return "—";
    const [, sign, whole, fraction = ""] = match;
    const grouped = whole.replace(/^0+(?=\d)/, "").replace(/\B(?=(\d{3})+(?!\d))/g, ",");
    return `${sign ? "-" : ""}$${grouped}.${fraction.padEnd(2, "0")}`;
}

const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];

/**
 * Formats the backend's zone-less LocalDateTime ("2026-11-24T09:05:00") as "24 Nov 2026, 9:05 am".
 * The value is café-local time, so it is shown as written rather than converted to the browser's zone.
 */
export function formatDateTime(value) {
    if (!value) return "—";
    const match = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})/.exec(String(value));
    if (!match) return String(value);
    const [, year, month, day, hour, minute] = match;
    const h = Number(hour);
    const suffix = h < 12 ? "am" : "pm";
    const h12 = h % 12 === 0 ? 12 : h % 12;
    return `${Number(day)} ${MONTHS[Number(month) - 1]} ${year}, ${h12}:${minute} ${suffix}`;
}

/** Order status → label and badge tone (see components.css .status--*). */
const ORDER_STATUSES = {
    AWAITING_PAYMENT: { label: "Awaiting payment", tone: "warning" },
    PAYMENT_PENDING: { label: "Payment pending", tone: "pending" },
    PAID: { label: "Paid", tone: "success" },
};

/** Payment status → label and tone. */
const PAYMENT_STATUSES = {
    PENDING: { label: "Pending", tone: "pending" },
    COMPLETED: { label: "Completed", tone: "success" },
    FAILED: { label: "Declined", tone: "danger" },
    VOIDED: { label: "Voided", tone: "neutral" },
    PARTIALLY_REFUNDED: { label: "Partially refunded", tone: "neutral" },
    REFUNDED: { label: "Refunded", tone: "neutral" },
};

function titleCase(code) {
    return String(code)
        .toLowerCase()
        .split("_")
        .map((word) => word.charAt(0).toUpperCase() + word.slice(1))
        .join(" ");
}

export function orderStatus(code) {
    return ORDER_STATUSES[code] ?? { label: code ? titleCase(code) : "Unknown", tone: "neutral" };
}

export function paymentStatus(code) {
    return PAYMENT_STATUSES[code] ?? { label: code ? titleCase(code) : "Unknown", tone: "neutral" };
}

export function pluralize(count, singular, plural = `${singular}s`) {
    return `${count} ${count === 1 ? singular : plural}`;
}

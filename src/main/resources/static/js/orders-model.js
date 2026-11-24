/**
 * Muse Café order history model (Milestone 3, F6). Pure, unit-tested in Node; pages/orders.js renders it.
 *
 * GET /api/orders (OrderController.listOrders → OrderServiceImpl.listOrders): every order of the signed-in customer
 * (taken from the session; there is no customer parameter), newest first (ORDER BY CREATED_AT DESC), no paging or
 * filtering, each unpaid order reconciled with its payments when read. Each element has the same shape as
 * GET /api/orders/{id}: {orderId, orderNumber, status, items, subtotal, total, placedAt, paidAt,
 * payment: {status, statusReason, receiptNumber, …}|null, canRetryPayment}.
 *
 * The server's order is kept as is: nothing is re-sorted and no money is calculated, only formatted.
 */
import { formatDateTime, formatMoney, orderStatus, paymentStatus, pluralize } from "./format.js";
import { classifyOrder } from "./checkout.js";

/** What to tell the customer about each outcome; never suggests retrying a pending payment. */
const NEXT_STEP = {
    paid: null,
    declined: { tone: "warning", text: "The payment was declined. Open the order to try the payment again." },
    unpaid: { tone: "warning", text: "This order hasn't been paid yet. Open the order to pay for it." },
    pending: { tone: "info", text: "We're waiting to hear whether the payment went through. Please don't pay again." },
    waiting: { tone: "info", text: "A payment for this order is being processed." },
    unknown: { tone: "info", text: "Open the order to see its latest status." },
};

export function orderSummary(raw) {
    const outcome = classifyOrder(raw);
    const status = orderStatus(raw?.status);
    const payment = raw?.payment ?? null;
    const items = Array.isArray(raw?.items) ? raw.items : [];
    const id = typeof raw?.orderId === "string" ? raw.orderId : "";
    return {
        id,
        number: raw?.orderNumber ?? "",
        href: `/order.html?id=${encodeURIComponent(id)}`,
        placedAt: formatDateTime(raw?.placedAt),
        placedAtIso: typeof raw?.placedAt === "string" ? raw.placedAt.slice(0, 19) : "",
        total: formatMoney(raw?.total),
        status: raw?.status ?? "",
        statusLabel: status.label,
        statusTone: status.tone,
        paymentStatusCode: payment?.status ?? null,
        paymentLabel: payment ? paymentStatus(payment.status).label : "No payment yet",
        receiptNumber: payment?.receiptNumber || null,
        itemLabel: pluralize(items.reduce((sum, item) => sum + (Number.isInteger(item?.quantity) ? item.quantity : 0), 0), "item"),
        outcome,
        nextStep: NEXT_STEP[outcome],
    };
}

/** The whole history, in the server's order (newest first). Entries without an id are dropped. */
export function ordersModel(list) {
    const orders = (Array.isArray(list) ? list : []).filter((o) => o && typeof o.orderId === "string" && o.orderId).map(orderSummary);
    return {
        orders,
        count: orders.length,
        countLabel: pluralize(orders.length, "order"),
        isEmpty: orders.length === 0,
        needsAttention: orders.filter((o) => o.outcome === "declined" || o.outcome === "unpaid").length,
    };
}

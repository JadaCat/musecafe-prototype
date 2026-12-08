/**
 * Muse Café order view model (Milestone 3, F5). Pure, unit-tested in Node; pages/order.js renders it.
 * Item prices are the historical ones copied into the order at checkout; totals are the server's.
 */
import { formatDateTime, formatMoney, orderStatus, paymentStatus } from "./format.js";
import { classifyOrder } from "./checkout.js";

const MESSAGES = {
    paid: {
        title: "Order confirmed",
        tone: "success",
        heading: "Thank you, your order is confirmed",
        message: "Your payment was received and your order is recorded. Collecting orders in the café and staff preparation aren't part of this prototype.",
    },
    declined: {
        title: "Payment declined",
        tone: "warning",
        heading: "Your payment was declined",
        message: "Your order is saved and nothing was charged. Try the payment again below; you don't need to place a new order.",
    },
    unpaid: {
        title: "Payment not completed",
        tone: "warning",
        heading: "This order hasn't been paid yet",
        message: "Your order is saved. Complete the payment below; you don't need to place a new order.",
    },
    pending: {
        title: "Payment being confirmed",
        tone: "info",
        heading: "We're waiting to hear about your payment",
        message:
            "The payment processor hasn't told us whether your payment went through, so we won't try again automatically and you should not pay twice. In this prototype, pending payments are resolved by Muse Café staff, which isn't available through the website yet. You can check this order's status at any time.",
    },
    waiting: {
        title: "Payment in progress",
        tone: "info",
        heading: "A payment for this order is being processed",
        message: "Check the status again in a moment.",
    },
    unknown: {
        title: "Order status",
        tone: "info",
        heading: "Your order",
        message: "Check the status again in a moment.",
    },
};

export function orderModel(order) {
    const outcome = classifyOrder(order);
    const status = orderStatus(order?.status);
    const items = (Array.isArray(order?.items) ? order.items : []).map((item, index) => ({
        line: Number.isInteger(item?.lineNumber) ? item.lineNumber : index + 1,
        name: typeof item?.name === "string" ? item.name : "Menu item",
        unitPrice: formatMoney(item?.unitPrice),
        quantity: Number.isInteger(item?.quantity) ? item.quantity : 0,
        lineTotal: formatMoney(item?.lineTotal),
    }));
    const payment = order?.payment ?? null;
    return {
        id: order?.orderId ?? "",
        number: order?.orderNumber ?? "",
        status: order?.status ?? "",
        statusLabel: status.label,
        statusTone: status.tone,
        outcome,
        canRetry: order?.canRetryPayment === true && (outcome === "declined" || outcome === "unpaid"),
        items,
        itemCount: items.reduce((sum, item) => sum + item.quantity, 0),
        subtotal: formatMoney(order?.subtotal),
        total: formatMoney(order?.total),
        placedAt: formatDateTime(order?.placedAt),
        paidAt: order?.paidAt ? formatDateTime(order.paidAt) : null,
        receiptNumber: payment?.receiptNumber || null,
        paymentStatus: payment ? paymentStatus(payment.status) : null,
        paymentStatusCode: payment?.status ?? null,
        paymentReason: payment?.statusReason || null,
        ...MESSAGES[outcome],
    };
}

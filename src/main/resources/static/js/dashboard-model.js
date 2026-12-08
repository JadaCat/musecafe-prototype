/**
 * Muse Café dashboard view model (Milestone 3, F2). Turns the GET /api/dashboard response into display-ready
 * values. Pure, so it is unit-tested in Node; pages/dashboard.js renders it.
 *
 * Response (docs/API-REFERENCE.md): {account{customerId,name,email}, cart{cartId,itemCount,subtotal,
 * allItemsOrderable}, recentOrders[{orderId,orderNumber,status,total,placedAt,receiptNumber}]}.
 * itemCount is the number of units across all lines; subtotal counts orderable lines only.
 */
import { formatDateTime, formatMoney, orderStatus, pluralize } from "./format.js";

export const MAX_RECENT_ORDERS = 5;

export function dashboardModel(data) {
    const account = data?.account ?? {};
    const cart = data?.cart ?? {};
    const orders = Array.isArray(data?.recentOrders) ? data.recentOrders : [];
    const name = typeof account.name === "string" ? account.name.trim() : "";
    const itemCount = Number.isInteger(cart.itemCount) && cart.itemCount > 0 ? cart.itemCount : 0;

    return {
        account: {
            name: name || "Muse Café customer",
            firstName: name.split(/\s+/)[0] || "there",
            email: account.email ?? "",
        },
        cart: {
            itemCount,
            itemLabel: pluralize(itemCount, "item"),
            subtotal: formatMoney(cart.subtotal ?? "0.00"),
            isEmpty: itemCount === 0,
            hasUnavailableItems: itemCount > 0 && cart.allItemsOrderable === false,
        },
        orders: orders.slice(0, MAX_RECENT_ORDERS).map((order) => {
            const status = orderStatus(order.status);
            return {
                id: order.orderId,
                number: order.orderNumber ?? "",
                href: `/order.html?id=${encodeURIComponent(order.orderId ?? "")}`,
                placedAt: formatDateTime(order.placedAt),
                placedAtIso: typeof order.placedAt === "string" ? order.placedAt.slice(0, 19) : "",
                total: formatMoney(order.total),
                status: order.status ?? "",
                statusLabel: status.label,
                statusTone: status.tone,
                receiptNumber: order.receiptNumber || null,
            };
        }),
    };
}

/**
 * Items table (Milestone 3, F5), shared by checkout (current cart prices) and the order page (prices copied into the
 * order at checkout). Values arrive already formatted; nothing is calculated here.
 */
import { h } from "./dom.js";

/** @param {Array<{name: string, quantity: number, unitPrice: string, lineTotal: string}>} rows */
export function itemsTable(rows, caption) {
    return h(
        "table.items-table",
        null,
        h("caption.visually-hidden", { text: caption }),
        h(
            "thead",
            null,
            h("tr", null, h("th", { scope: "col", text: "Item" }), h("th.num", { scope: "col", text: "Qty" }), h("th.num", { scope: "col", text: "Price" }), h("th.num", { scope: "col", text: "Total" })),
        ),
        h(
            "tbody",
            null,
            rows.map((row) =>
                h(
                    "tr",
                    null,
                    h("th", { scope: "row", text: row.name }),
                    h("td.num", { "data-label": "Qty", text: String(row.quantity) }),
                    h("td.num", { "data-label": "Price", text: row.unitPrice }),
                    h("td.num", { "data-label": "Total", text: row.lineTotal }),
                ),
            ),
        ),
    );
}


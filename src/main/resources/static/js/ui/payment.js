/**
 * Demonstration payment selector (Milestone 3, F5), shared by checkout and the order page's payment retry.
 * Only the simulated processor's test tokens can be chosen; there is no card-number field anywhere.
 */
import { h } from "./dom.js";
import { PAYMENT_OPTIONS, DEFAULT_TOKEN } from "../checkout.js";

/**
 * @param {{name: string, selected?: string, lockedTo?: string|null, legend?: string}} options
 *   lockedTo: show only this option, checked and not changeable (resending an earlier attempt unchanged)
 * @returns {{element: HTMLElement, value: () => string}}
 */
export function paymentSelector({ name, selected = DEFAULT_TOKEN, lockedTo = null, legend = "Demonstration payment" }) {
    const options = lockedTo ? PAYMENT_OPTIONS.filter((o) => o.token === lockedTo) : PAYMENT_OPTIONS;
    const noteId = `${name}-note`;
    const fieldset = h(
        "fieldset.payment",
        { "aria-describedby": noteId },
        h("legend.payment__legend", { text: legend }),
        h(
            "p.payment__note",
            { id: noteId },
            h("strong", { text: "Payments are simulated. " }),
            "No card details are needed and no real money is charged. Choose how the demonstration payment should behave.",
        ),
        h(
            "div.payment__options",
            null,
            options.map((option) => {
                const id = `${name}-${option.token}`;
                return h(
                    "label.payment__option",
                    { for: id },
                    h("input", {
                        type: "radio",
                        name,
                        id,
                        value: option.token,
                        checked: option.token === (lockedTo ?? selected),
                        disabled: Boolean(lockedTo),
                        "aria-describedby": `${id}-desc`,
                    }),
                    h(
                        "span.payment__text",
                        null,
                        h("span.payment__label", { text: option.label }),
                        h("span.payment__desc", { id: `${id}-desc` }, h("code", { text: option.token }), ` · ${option.description}`),
                    ),
                );
            }),
        ),
    );
    return {
        element: fieldset,
        value: () => fieldset.querySelector(`input[name="${name}"]:checked`)?.value ?? "",
    };
}

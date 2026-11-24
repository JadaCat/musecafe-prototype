/**
 * Placeholder screen (Milestone 3, F1). The page frame, navigation and auth guard are real; the
 * screen's content arrives in a later phase (named by <main data-phase="F2">).
 */
import { initLayout } from "../layout.js";
import { replace } from "../ui/dom.js";
import { button, emptyState } from "../ui/components.js";

if (initLayout()) {
    const slot = document.getElementById("screen");
    const phase = document.getElementById("main")?.dataset.phase ?? "a later phase";
    if (slot) {
        replace(
            slot,
            emptyState({
                title: "This screen is being brewed",
                message: `The layout is ready; this screen's content arrives in phase ${phase}.`,
                iconName: "sparkle",
                action: button("Back to the home page", { variant: "secondary", href: "/" }),
            }),
        );
    }
}

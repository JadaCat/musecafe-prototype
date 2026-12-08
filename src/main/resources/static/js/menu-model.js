/**
 * Muse Café menu model (Milestone 3, F3). Pure functions, unit-tested in Node; pages/menu.js renders them.
 *
 * GET /api/menu (docs/API-REFERENCE.md, MenuItemSummary): [{menuItemId, name, price, categoryName, orderable}],
 * already ordered by category display order, then category name, then item name. There is no separate category
 * list: categories are derived from categoryName, in the order they first appear. price is a two-decimal string.
 * The endpoint currently returns orderable items only, but `orderable` is honoured so an unavailable item (or one
 * found unavailable later) is shown as such.
 */
import { formatMoney } from "./format.js";

export const ALL = "all";
const UNCATEGORISED = "Other";

/** URL-safe identifier for a category name ("Tea & Other Drinks" → "tea-other-drinks"). */
export function slugify(name) {
    const slug = String(name)
        .normalize("NFKD")
        .replace(/[̀-ͯ]/g, "")
        .toLowerCase()
        .replace(/[^a-z0-9]+/g, "-")
        .replace(/^-+|-+$/g, "");
    return slug || "category";
}

/** One API item → display item, or null when it lacks an id or name. */
export function toMenuItem(raw) {
    if (!raw || typeof raw.menuItemId !== "string" || !raw.menuItemId || typeof raw.name !== "string" || !raw.name.trim()) {
        return null;
    }
    const category = typeof raw.categoryName === "string" && raw.categoryName.trim() ? raw.categoryName.trim() : UNCATEGORISED;
    return {
        id: raw.menuItemId,
        name: raw.name.trim(),
        price: formatMoney(raw.price),
        category,
        orderable: raw.orderable === true,
    };
}

/**
 * Groups the API list by category, keeping the API's order of categories and of items within them.
 * @returns {{categories: Array<{slug: string, name: string, items: object[], availableCount: number}>,
 *            itemCount: number, availableCount: number}}
 */
export function groupMenu(rawItems) {
    const byName = new Map();
    const usedSlugs = new Set([ALL]);
    for (const raw of Array.isArray(rawItems) ? rawItems : []) {
        const item = toMenuItem(raw);
        if (!item) continue;
        let category = byName.get(item.category);
        if (!category) {
            let slug = slugify(item.category);
            for (let n = 2; usedSlugs.has(slug); n++) slug = `${slugify(item.category)}-${n}`;
            usedSlugs.add(slug);
            category = { slug, name: item.category, items: [], availableCount: 0 };
            byName.set(item.category, category);
        }
        category.items.push(item);
        if (item.orderable) category.availableCount++;
    }
    const categories = [...byName.values()];
    const itemCount = categories.reduce((sum, c) => sum + c.items.length, 0);
    const availableCount = categories.reduce((sum, c) => sum + c.availableCount, 0);
    return { categories, itemCount, availableCount };
}

/** The filter options: "All items" first, then one per category, each with its item count. */
export function filterOptions(menu) {
    return [
        { slug: ALL, label: "All items", count: menu.itemCount },
        ...menu.categories.map((c) => ({ slug: c.slug, label: c.name, count: c.items.length })),
    ];
}

/** Normalises a requested filter (from the URL or a click): unknown values are kept so the page can say so. */
export function normaliseFilter(value) {
    return typeof value === "string" && value.trim() ? value.trim().toLowerCase() : ALL;
}

/**
 * The categories visible for a filter. ALL → every category; a known slug → that category; an unknown slug →
 * none (the page shows the empty-category state).
 */
export function visibleCategories(menu, filter) {
    const selected = normaliseFilter(filter);
    if (selected === ALL) return menu.categories;
    return menu.categories.filter((c) => c.slug === selected);
}

/** Screen-reader summary of what the filter shows. */
export function filterSummary(menu, filter) {
    const selected = normaliseFilter(filter);
    const shown = visibleCategories(menu, selected);
    const count = shown.reduce((sum, c) => sum + c.items.length, 0);
    const noun = count === 1 ? "item" : "items";
    if (selected === ALL) return `Showing all ${count} ${noun}.`;
    if (shown.length === 0) return "No items in this category.";
    return `Showing ${count} ${noun} in ${shown[0].name}.`;
}

/** Marks one item unavailable (e.g. after the cart API answers 409); returns a new menu. */
export function markUnavailable(menu, itemId) {
    let changed = false;
    const categories = menu.categories.map((category) => {
        if (!category.items.some((i) => i.id === itemId && i.orderable)) return category;
        changed = true;
        const items = category.items.map((i) => (i.id === itemId ? { ...i, orderable: false } : i));
        return { ...category, items, availableCount: items.filter((i) => i.orderable).length };
    });
    if (!changed) return menu;
    return { categories, itemCount: menu.itemCount, availableCount: categories.reduce((s, c) => s + c.availableCount, 0) };
}

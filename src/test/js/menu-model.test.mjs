// Menu data transformation and category filtering (Milestone 3, F3). Run: node --test src/test/js/*.test.mjs
import { test } from "node:test";
import assert from "node:assert/strict";
import {
    ALL, filterOptions, filterSummary, groupMenu, markUnavailable, normaliseFilter, slugify, toMenuItem, visibleCategories,
} from "../../main/resources/static/js/menu-model.js";

// Shape and order as returned by GET /api/menu (MenuItemSummary), from the development sample menu.
const API = [
    { menuItemId: "id-espresso", name: "Espresso", price: "3.00", categoryName: "Coffee", orderable: true },
    { menuItemId: "id-cappuccino", name: "Cappuccino", price: "4.50", categoryName: "Coffee", orderable: true },
    { menuItemId: "id-matcha", name: "Matcha Latte", price: "5.00", categoryName: "Tea & Other Drinks", orderable: true },
    { menuItemId: "id-psl", name: "Pumpkin Spice Latte", price: "5.25", categoryName: "Tea & Other Drinks", orderable: false },
    { menuItemId: "id-croissant", name: "Butter Croissant", price: "3.50", categoryName: "Bakery", orderable: true },
];

test("items are normalised with formatted string prices", () => {
    assert.deepEqual(toMenuItem(API[1]), { id: "id-cappuccino", name: "Cappuccino", price: "$4.50", category: "Coffee", orderable: true });
    assert.equal(toMenuItem({ ...API[1], price: "12" }).price, "$12.00");
});

test("availability: only orderable === true counts as available", () => {
    assert.equal(toMenuItem(API[3]).orderable, false);
    assert.equal(toMenuItem({ ...API[0], orderable: "true" }).orderable, false);
    assert.equal(toMenuItem({ ...API[0], orderable: undefined }).orderable, false);
});

test("invalid items are skipped; a missing category becomes Other", () => {
    assert.equal(toMenuItem(null), null);
    assert.equal(toMenuItem({ name: "No id" }), null);
    assert.equal(toMenuItem({ menuItemId: "x", name: "  " }), null);
    assert.equal(toMenuItem({ menuItemId: "x", name: "Mystery", price: "1.00", categoryName: null, orderable: true }).category, "Other");
});

test("grouping keeps the API's category and item order", () => {
    const menu = groupMenu(API);
    assert.deepEqual(menu.categories.map((c) => c.name), ["Coffee", "Tea & Other Drinks", "Bakery"]);
    assert.deepEqual(menu.categories[0].items.map((i) => i.name), ["Espresso", "Cappuccino"]);
    assert.equal(menu.itemCount, 5);
    assert.equal(menu.availableCount, 4);
    assert.deepEqual(menu.categories.map((c) => c.availableCount), [2, 1, 1]);
});

test("category slugs are URL-safe and unique, never 'all'", () => {
    assert.equal(slugify("Tea & Other Drinks"), "tea-other-drinks");
    assert.equal(slugify("Café Crème"), "cafe-creme");
    assert.equal(slugify("!!!"), "category");
    const menu = groupMenu([
        { menuItemId: "a", name: "A", price: "1.00", categoryName: "All", orderable: true },
        { menuItemId: "b", name: "B", price: "1.00", categoryName: "Tea & Cake", orderable: true },
        { menuItemId: "c", name: "C", price: "1.00", categoryName: "Tea + Cake", orderable: true },
    ]);
    assert.deepEqual(menu.categories.map((c) => c.slug), ["all-2", "tea-cake", "tea-cake-2"]);
});

test("empty or malformed responses give an empty menu", () => {
    for (const value of [[], null, undefined, "nope", { data: [] }]) {
        const menu = groupMenu(value);
        assert.equal(menu.itemCount, 0);
        assert.deepEqual(menu.categories, []);
    }
});

test("filter options: All items first, then each category with counts (nothing hard-coded)", () => {
    assert.deepEqual(filterOptions(groupMenu(API)), [
        { slug: ALL, label: "All items", count: 5 },
        { slug: "coffee", label: "Coffee", count: 2 },
        { slug: "tea-other-drinks", label: "Tea & Other Drinks", count: 2 },
        { slug: "bakery", label: "Bakery", count: 1 },
    ]);
    const other = groupMenu([{ menuItemId: "z", name: "Z", price: "2.00", categoryName: "Seasonal Specials", orderable: true }]);
    assert.deepEqual(filterOptions(other).map((o) => o.label), ["All items", "Seasonal Specials"]);
});

test("category filtering: all, one category, unknown category", () => {
    const menu = groupMenu(API);
    assert.equal(visibleCategories(menu, ALL).length, 3);
    assert.equal(visibleCategories(menu, undefined).length, 3);
    assert.equal(visibleCategories(menu, "").length, 3);
    assert.deepEqual(visibleCategories(menu, "bakery").map((c) => c.name), ["Bakery"]);
    assert.deepEqual(visibleCategories(menu, " Coffee ").map((c) => c.name), ["Coffee"], "case and spaces ignored");
    assert.deepEqual(visibleCategories(menu, "smoothies"), [], "unknown → empty-category state");
});

test("normaliseFilter", () => {
    assert.equal(normaliseFilter(null), ALL);
    assert.equal(normaliseFilter("  "), ALL);
    assert.equal(normaliseFilter("Bakery"), "bakery");
});

test("filter summaries for screen readers", () => {
    const menu = groupMenu(API);
    assert.equal(filterSummary(menu, ALL), "Showing all 5 items.");
    assert.equal(filterSummary(menu, "bakery"), "Showing 1 item in Bakery.");
    assert.equal(filterSummary(menu, "coffee"), "Showing 2 items in Coffee.");
    assert.equal(filterSummary(menu, "smoothies"), "No items in this category.");
});

test("markUnavailable flips one item and the counts, without mutating the original", () => {
    const menu = groupMenu(API);
    const after = markUnavailable(menu, "id-cappuccino");
    assert.equal(after.categories[0].items[1].orderable, false);
    assert.equal(after.categories[0].availableCount, 1);
    assert.equal(after.availableCount, 3);
    assert.equal(menu.categories[0].items[1].orderable, true, "original untouched");
    assert.equal(markUnavailable(menu, "id-psl"), menu, "already unavailable: same object");
    assert.equal(markUnavailable(menu, "missing"), menu);
});

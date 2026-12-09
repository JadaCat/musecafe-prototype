# Muse Café — User Journey Map and Requirements Traceability (CEN 4021 Deliverable 5, Section 5.1)

| | |
|---|---|
| System | Muse Café: Café and Creative Workspace Management System (customer website and back-end API) |
| Repository and branch | `JadaCat/musecafe-prototype`, branch `phase-3-frontend` |
| Baseline | Commit `66ba1bd` (Milestone 5 approved): functional tests 20/20, browser 845/845, Java 219/219, JavaScript 140/140; GitHub Actions run #24 passed |
| Diagrams | [`diagrams/user-journey-map.png`](diagrams/user-journey-map.png) (journey map) and [`diagrams/user-journey-flow.png`](diagrams/user-journey-flow.png) (decision and recovery flow); sources in [`diagrams/`](diagrams/) |
| Companion documents | [`DELIVERABLE-5-FUNCTIONAL-TESTING.md`](DELIVERABLE-5-FUNCTIONAL-TESTING.md), [`FUNCTIONAL-TEST-MATRIX.md`](FUNCTIONAL-TEST-MATRIX.md), [`API-REFERENCE.md`](API-REFERENCE.md), [`FRONTEND-ARCHITECTURE.md`](FRONTEND-ARCHITECTURE.md) |

---

## 1. Purpose and scope

### Purpose

This document presents the user journey map for the Muse Café prototype. It describes how a customer moves through
the system, from the first visit to the review of past orders, and traces every stage of that journey to the screens,
API endpoints, functional components and functional test cases that implement and verify it.

### Basis

The journey map describes the behaviour **as implemented and verified**, not as originally envisioned. Every
statement was taken from one of these sources:

* the website pages and their scripts (`src/main/resources/static`);
* the API routes (`ApiRequestMapper`) and [`API-REFERENCE.md`](API-REFERENCE.md);
* the functional-component references in the code (`FC-01`, `FC-02`, `FC-04`, `FC-05`, `FC-08`);
* the Milestone 4 integration evidence ([`MILESTONE-4-NOTES.md`](MILESTONE-4-NOTES.md), the complete-journey browser
  suite `journey.e2e.mjs`);
* the Milestone 5 functional testing documentation (TC-01 to TC-20).

### Scope

* **In scope:** the customer journey Landing Page → Registration/Login → Dashboard → Menu → Cart → Checkout →
  Payment → Order Confirmation → Order History, including its decision points, error states and recovery paths.
* **Out of scope:** touchpoints that the wider Muse Café design anticipates but the prototype does not implement.
  These include staff order handling, collection at the counter, workspace reservation, loyalty and inventory.
  They are identified explicitly in the diagram and in §9 so that implemented and unimplemented touchpoints can't be
  confused.

## 2. Stakeholders and users

### 2.1 Primary users (interact with the prototype)

| User | Role in the system | What they can do in the prototype |
|---|---|---|
| **Visitor** (not signed in) | Anonymous | Open the landing page and the menu; browse and filter the menu; register; sign in. Any customer operation (e.g. *Add to cart*) leads to the sign-in page and returns to the item afterwards |
| **Customer** (registered) | `CUSTOMER` role with a customer profile | The complete journey: dashboard, cart, checkout, simulated payment, confirmation and receipt, order history, sign-out. Customers can only ever see their own data (TC-15) |

### 2.2 Staff and administrative stakeholders

The account model defines three staff roles: `BARISTA`, `MANAGER` and `ADMINISTRATOR` (`common/Role.java`).

| Stakeholder | Interest | Interaction with the prototype |
|---|---|---|
| Baristas and counter staff | Prepare and hand over orders; resolve pending payments | **Limited.** A staff account can sign in and browse the menu. Every customer page shows an explanation, and every customer endpoint refuses the account (403, TC-16). There is no staff interface, no order-preparation workflow and no web endpoint for resolving pending payments |
| Café manager | Menu, inventory, payments and loyalty administration | **None through the website.** Menu administration (FC-02), inventory (FC-05), staff payment operations (FC-04) and loyalty (FC-08) exist as back-end Java modules, but no HTTP route exposes them |
| System administrator | Accounts and roles | **None through the website.** Staff accounts can't be created through the website; tests create them in the service layer or the throwaway database |

### 2.3 Other stakeholders

| Stakeholder | Relevance |
|---|---|
| Café owner / business | Benefits from online ordering and pay-ahead. Not a system user |
| Payment processor (external system) | Authorises card payments. **Simulated** in the prototype by `StubCardPaymentProcessor`, with demonstration tokens for approved, declined and unknown outcomes |
| Suppliers | Modelled in the inventory module (`Supplier`); not reachable through the website |
| Development team and course evaluators | Build, verify and assess the prototype; the primary audience of this documentation |

**Summary:** only **visitors and customers** interact meaningfully with the prototype. Staff accounts are
recognised and correctly restricted. The other stakeholders are represented in the domain model or by a simulated
service.

## 3. Journey overview

The verified customer journey has nine phases:

**1 Landing Page → 2 Registration/Login → 3 Dashboard → 4 Menu → 5 Cart → 6 Checkout → 7 Payment → 8 Order
Confirmation → 9 Order History**

All nine phases are implemented and verified:

* **End to end** by the complete-journey browser test (`journey.e2e.mjs`, 16 steps at desktop, tablet and mobile
  sizes; TC-20) and by `CustomerJourneyEndToEndTest` at API level.
* **Phase by phase** by test cases TC-01 to TC-19.

Phase 7 (Payment) uses a simulated payment processor rather than a real gateway.

Every page shares a header with *Menu*, *Dashboard*, *Orders* and *Cart* links (`layout.js`), so a customer can move
between phases in any order once signed in. The order shown is the primary path, the one the test suite walks.

Four properties hold across the whole journey:

* **The server is authoritative.** Prices, totals, availability and order status are calculated by the back end, and
  the website shows changes only after the server confirms them.
* **Customer data is isolated.** The customer is always taken from the session, never from the request.
* **Payments are safe.** Checkout is idempotent: lost responses, refreshes and double clicks never produce a second
  order or payment. An unknown payment outcome is never retried automatically.
* **Errors are explicit.** Every page has loading, empty and error states. A failure is never presented as success.

## 4. Detailed journey map

Each phase below gives the user objective, user actions, user-interface interactions, system responses, supporting
screens and functional components, implementation status, and related test cases. Functional-component IDs are
those of the Deliverable 4 component design (FC-01 to FC-10). **Correction (Milestone 6 D3):** the first version of
this document marked the cart, checkout, order and dashboard features "No FC ID" because Deliverable 4 was not in
the repository. Deliverable 4 defines FC-03 Order Management as covering the cart, quantity changes, item removal,
total calculation and order submission, so these features are now traced to FC-03.

### Phase 1 — Landing page

| | |
|---|---|
| User objective | Learn what Muse Café offers and start an order |
| User actions | Read the introduction and the three feature cards; look at the menu preview; choose *Order from the menu* or *Sign in or create an account* |
| UI interactions | Hero section with two calls to action; preview of the first three menu items; shared header and footer |
| System responses | Loads the preview from `GET /api/menu` (public). The header and the hero button follow the sign-in state: a signed-in customer sees *Go to your dashboard* |
| Decision points / errors | *Signed in?* changes the hero button. A failed preview load shows an error with *Try again*; an empty menu shows an explanatory empty state |
| Screens | `index.html` (`js/pages/home.js`) |
| Functional components | FC-02 Menu Management (public menu) |
| Status | **Implemented** |
| Test cases | TC-04, TC-18, TC-20 |

### Phase 2 — Registration and login

| | |
|---|---|
| User objective | Create an account, or sign in, securely |
| User actions | Choose the *Sign in* or *Create account* tab; enter first and last name, e-mail and password (twice when registering); submit; later, sign out |
| UI interactions | Tabbed form; inline field errors with focus on the first invalid field; one submission at a time; password cleared after a failed sign-in |
| System responses | The website validates fields before sending (e-mail format, 8–128-character password, matching confirmation). `POST /api/accounts` creates the customer and signs them in. `POST /api/auth/login` issues a bearer session (30 minutes, in memory). After sign-in the customer returns to the requested page, if that page is on the site (otherwise the dashboard). `POST /api/auth/logout` ends the session on the server and in the browser |
| Decision points / errors | *New or returning customer?* (tab). Invalid fields → field errors, nothing sent. Duplicate e-mail (case-insensitive) → error on the e-mail field. Wrong password → generic error. Protected page while signed out → redirect to sign-in with `next`. **Expired session** on any page → "Your session has ended" and return after signing in |
| Screens | `login.html` (`js/pages/login.js`, `auth.js`, `session.js`, `redirect.js`) |
| Functional components | FC-01 User & Account Management |
| Status | **Implemented** |
| Test cases | TC-01, TC-02, TC-03, TC-17, TC-20 |

### Phase 3 — Dashboard

| | |
|---|---|
| User objective | See their account, current cart and recent orders at a glance |
| User actions | Read the account and cart summaries; open a recent order; go to the menu, the cart or *View all orders* |
| UI interactions | Account card (name, e-mail), cart card (item count and subtotal, or *Browse the menu* when empty), *Recent orders* list with number, date, total, status badge and receipt |
| System responses | `GET /api/dashboard` returns the account, the cart summary and the **five most recent** orders |
| Decision points / errors | *Staff account?* → an explanation, with no customer data and no retry. Load failure → *Try again*. No orders → empty state |
| Screens | `dashboard.html` (`js/pages/dashboard.js`, `dashboard-model.js`) |
| Functional components | FC-01 User & Account Management (account identity) and FC-03 Order Management (cart summary, recent orders), combined in one request by the dashboard service |
| Status | **Implemented** |
| Test cases | TC-14, TC-16, TC-20 |

### Phase 4 — Menu

| | |
|---|---|
| User objective | Find drinks and food and add them to the order |
| User actions | Choose a category (*All items*, Coffee, Tea & Other Drinks, Bakery, Light Bites) with mouse or keyboard; *Add to cart*; *View cart* from the confirmation notice |
| UI interactions | Category filter buttons; item cards with name, description, price and availability; a status announcement for screen readers; a confirmation notice after adding |
| System responses | `GET /api/menu` lists orderable items in category order. Filtering happens without a reload, updates the URL (`?category=…`) and announces the result. `POST /api/cart/items` adds the item; the notice appears only after the server confirms |
| Decision points / errors | *Signed in?* No → sign-in, then back to the item, with nothing added. *Item still available?* No (made unavailable after the page loaded) → the server answers 409, the card is marked *Unavailable* and nothing is added. Unknown category in the URL → empty-category state. Load failure → *Try again* |
| Screens | `menu.html` (`js/pages/menu.js`, `menu-model.js`) |
| Functional components | FC-02 Menu Management; FC-03 Order Management (add to cart) |
| Status | **Implemented** |
| Test cases | TC-04, TC-05, TC-19, TC-20 |

### Phase 5 — Cart

| | |
|---|---|
| User objective | Review and adjust the order before paying |
| User actions | Change a quantity with +, − or by typing; *Remove* a line; *Clear cart*; *Continue shopping*; *Go to checkout* |
| UI interactions | Line items with quantity controls and line totals; a summary with the subtotal; a confirmation dialog for *Clear cart*; status announcements |
| System responses | `PUT /api/cart/items/{menuItemId}`, `DELETE /api/cart/items/{menuItemId}` and `DELETE /api/cart`. The server recalculates totals at current prices. One change is in flight at a time; quantities are limited to 1–99 (typing 0 removes the line) |
| Decision points / errors | *Cart eligible for checkout?* An empty cart, or a line that is no longer available, disables *Go to checkout* and gives the reason; unavailable lines are flagged and left out of the subtotal. Invalid input (100, −1, text) is refused without a request. The 100th unit is blocked (+ is disabled at 99; DEF-T2-01 fixed). Cancelling *Clear cart* sends nothing. A failed update keeps the previous value |
| Screens | `cart.html` (`js/pages/cart.js`, `cart-model.js`, `cart-editor.js`, `cart-actions.js`) |
| Functional components | FC-03 Order Management (cart, quantities, removal, totals); FC-02 for item availability |
| Status | **Implemented** |
| Test cases | TC-05, TC-06, TC-07, TC-08, TC-19 |

### Phase 6 — Checkout

| | |
|---|---|
| User objective | Confirm the items and total before committing to the order |
| User actions | Review items, quantities and total; *Edit cart* or *Back to cart*; continue to payment |
| UI interactions | An order summary calculated by the server ("Prices and totals are calculated by Muse Café"); the payment section (Phase 7) on the same page |
| System responses | Shows the server's cart summary. *Place order* is available only for an eligible cart |
| Decision points / errors | Empty cart → "Your cart is empty now". An item becomes unavailable before the final check → the server refuses checkout (409), the reason is explained and **no order is created**. *Unfinished checkout?* If an earlier attempt lost its response, the page offers *Finish my checkout*, which repeats the request with the same `Idempotency-Key` and shows the same order. A session that expires at *Place order* is handled the same way, after signing in |
| Screens | `checkout.html` (`js/pages/checkout.js`, `checkout.js`, `checkout-attempt.js`) |
| Functional components | FC-03 Order Management (order submission); FC-04 Payment Management (payment request) |
| Status | **Implemented** |
| Test cases | TC-08, TC-13, TC-19, TC-20 |

### Phase 7 — Payment

| | |
|---|---|
| User objective | Pay once, safely, and know the outcome |
| User actions | Choose one of three labelled simulated options (*Approved payment*, *Declined payment*, *Unknown payment outcome*); click *Place order* |
| UI interactions | Radio options with explanations and the notice "Payments are simulated"; **no card-number field**; the button is disabled while the request runs |
| System responses | `POST /api/checkout` with an `Idempotency-Key` header and a demonstration token. The server creates the order from the cart (the cart is checked out), attempts the payment, and always answers 200 with the order. Repeated clicks or requests with the same key return the same order |
| Decision points / errors | *Payment outcome?* **Approved** → `PAID` with a receipt. **Declined** → `AWAITING_PAYMENT`, retry allowed on the same order. **Unknown** → `PAYMENT_PENDING`, never retried automatically and no retry offered. A card number sent to the API is refused (400) |
| Screens | `checkout.html` (`js/ui/payment.js`) |
| Functional components | FC-04 Payment (simulated processor `StubCardPaymentProcessor`) |
| Status | **Implemented with a simulated external service** (no real gateway; see §9) |
| Test cases | TC-09, TC-11, TC-12, TC-13 |

### Phase 8 — Order confirmation

| | |
|---|---|
| User objective | Get proof of the order and its receipt |
| User actions | Read the order and receipt numbers; after a decline, choose another option and *Try payment again*; for a pending payment, *Check status again*; go to the dashboard |
| UI interactions | "Thank you, your order is confirmed" with order number, status badge, items at the prices charged ("Prices as they were when the order was placed"), total, and payment and receipt details. The receipt reads "Issued once the order is paid" until payment succeeds |
| System responses | `GET /api/orders/{orderId}` returns the order, reconciled with its payments. `POST /api/orders/{orderId}/payment` retries a declined payment on the **same** order |
| Decision points / errors | Declined → retry form; a lost retry response is reconciled by reloading the order. Pending → explanation and a read-only status check ("Checking only reads the order. It never starts another payment."). Another customer's order or a malformed link → "Order not found", with nothing disclosed |
| Screens | `order.html?id=…` (`js/pages/order.js`, `order-model.js`) |
| Functional components | FC-03 Order Management (order record); FC-04 Payment Management for the receipt and retry |
| Status | **Implemented** |
| Test cases | TC-10, TC-11, TC-12, TC-15 |

### Phase 9 — Order history

| | |
|---|---|
| User objective | Review past orders and their status |
| User actions | Scan the list; *View order* to reopen a confirmation; sign out and sign in again later |
| UI interactions | Orders newest first, each with number, date, total, order status, payment status and receipt ("Not issued" when unpaid) |
| System responses | `GET /api/orders` returns all of the customer's orders. The values equal those on the confirmation and the dashboard. The data persists across sign-out and an application restart |
| Decision points / errors | No orders → empty state. Load failure → *Try again*. Another customer's orders are never listed |
| Screens | `orders.html` (`js/pages/orders.js`, `orders-model.js`) |
| Functional components | FC-03 Order Management (order history) |
| Status | **Implemented** |
| Test cases | TC-14, TC-15, TC-17, TC-20 |

## 5. Visual diagram

Two complementary diagrams are provided. Both are in [`diagrams/`](diagrams/) and are suitable for inclusion in the
final Word report.

### 5.1 Customer journey map

![Muse Café customer journey map](diagrams/user-journey-map.png)

*Figure 1. Customer journey map.* For each of the nine phases, in chronological order, it shows:

* the user objective, user actions and system responses;
* decision points and error and recovery states (red band);
* the functional component, the related test cases and the implementation status;
* touchpoints outside the prototype (grey dashed panel).

File: `diagrams/user-journey-map.png` (3200 × 2212 px, landscape; best placed on a landscape page). The source is
`diagrams/user-journey-map.html`.

### 5.2 Journey flow with decision points and recovery paths

![Muse Café customer journey flow](diagrams/user-journey-flow.png)

*Figure 2. Journey flow.* It shows the main path, the decision points (diamonds), error and recovery paths (red),
the simulated payment (amber) and unimplemented touchpoints (grey, dashed).

Files: `diagrams/user-journey-flow.png` (portrait) and `diagrams/user-journey-flow.svg` (vector). The source,
`diagrams/user-journey-flow.mmd`, is also reproduced below; GitHub renders it directly:

```mermaid
flowchart TB
    classDef step fill:#e6f2ea,stroke:#2f6b45,color:#1f3d2a
    classDef sim fill:#fbf0d9,stroke:#8a5a00,color:#4d3300
    classDef err fill:#fbeaea,stroke:#9b2c2c,color:#5c1a1a
    classDef dec fill:#ffffff,stroke:#4a3426,color:#2b2420
    classDef out fill:#f1f1f1,stroke:#8a8a8a,color:#555555,stroke-dasharray: 5 4

    L["1 Landing page<br/>index.html"]:::step --> S{"Signed in?"}:::dec
    S -- "No" --> A["2 Register / sign in<br/>login.html"]:::step
    S -- "Yes" --> D
    A --> V{"Valid credentials<br/>and input?"}:::dec
    V -- "No" --> AE["Inline field errors;<br/>duplicate e-mail;<br/>generic sign-in error"]:::err
    AE --> A
    V -- "Yes" --> R{"Customer<br/>account?"}:::dec
    R -- "No (staff role)" --> ST["Explanation shown;<br/>customer operations<br/>refused (403)"]:::err
    R -- "Yes" --> D["3 Dashboard<br/>dashboard.html"]:::step
    D --> M["4 Menu<br/>menu.html"]:::step
    M --> AV{"Item still<br/>available?"}:::dec
    AV -- "No" --> UA["Card marked Unavailable;<br/>nothing added (409)"]:::err
    UA --> M
    AV -- "Yes" --> C["5 Cart<br/>cart.html"]:::step
    C --> EL{"Cart eligible?<br/>non-empty, all available"}:::dec
    EL -- "No" --> CB["Checkout disabled<br/>with the reason"]:::err
    CB --> C
    EL -- "Yes" --> K["6 Checkout<br/>checkout.html"]:::step
    K --> P["7 Payment<br/>simulated processor"]:::sim
    P --> O{"Payment<br/>outcome?"}:::dec
    O -- "Approved" --> OK["8 Order confirmation<br/>PAID + receipt"]:::step
    O -- "Declined" --> DE["AWAITING_PAYMENT<br/>Try payment again<br/>(same order)"]:::err
    DE --> P
    O -- "Unknown" --> PE["PAYMENT_PENDING<br/>never retried;<br/>Check status again"]:::err
    PE -.-> SR["Staff resolution<br/>(not in website)"]:::out
    K -. "Lost response /<br/>refresh" .-> RC["Finish my checkout<br/>(same Idempotency-Key,<br/>same order)"]:::err
    RC --> O
    OK --> H["9 Order history<br/>orders.html"]:::step
    H --> X["Sign out /<br/>sign in again"]:::step
    X -. "data persists" .-> H
    OK -.-> PU["Pickup and staff<br/>preparation<br/>(not implemented)"]:::out

    SE["Session expired<br/>(any signed-in page)"]:::err -- "Your session has ended" --> A
```

**Regenerating the images.** Both are produced with the repository's existing browser tooling (Playwright with
Chromium) and a local copy of Mermaid 11:

```bash
node tools/render-journey-diagrams.mjs --mermaid <path to mermaid.min.js>
```

## 6. Implemented screens and components

### 6.1 Website screens

| Screen | File | Journey phase | Access |
|---|---|---|---|
| Landing page | `index.html` | 1 | Public |
| Sign in / Create account | `login.html` | 2 | Public |
| Dashboard | `dashboard.html` | 3 | Customer |
| Menu | `menu.html` | 4 | Public browsing; customer to add |
| Cart | `cart.html` | 5 | Customer |
| Checkout and payment | `checkout.html` | 6, 7 | Customer |
| Order confirmation | `order.html?id=…` | 8 | Customer (owner of the order) |
| Order history | `orders.html` | 9 | Customer |
| Design system | `styleguide.html` | — (developer reference, linked in the footer) | Public |

Shared front-end modules:

* `layout.js`: header, navigation and footer;
* `api.js`: the API client and envelope handling;
* `session.js` and `auth.js`: the session;
* `redirect.js`: safe return destinations;
* `format.js`: money and status labels;
* `ui/`: shared components.

### 6.2 Back-end API endpoints (all routed in the prototype)

| Endpoint | Access | Journey phase |
|---|---|---|
| `POST /api/accounts` | Public | 2 Registration |
| `POST /api/auth/login`, `POST /api/auth/logout`, `GET /api/me` | Public / signed in | 2 Login and logout |
| `GET /api/dashboard` | Customer | 3 Dashboard |
| `GET /api/menu` | Public | 1 Landing preview, 4 Menu |
| `GET /api/cart`; `POST /api/cart/items`; `PUT` and `DELETE /api/cart/items/{menuItemId}`; `DELETE /api/cart` | Customer | 4 Add to cart, 5 Cart |
| `POST /api/checkout` (`Idempotency-Key`) | Customer | 6 Checkout, 7 Payment |
| `POST /api/orders/{orderId}/payment` | Customer (owner) | 8 Retry after a decline |
| `GET /api/orders/{orderId}` | Customer (owner) | 8 Order confirmation |
| `GET /api/orders` | Customer | 9 Order history |

### 6.3 Functional components

| ID | Name (Deliverable 4) | Role in the customer journey | Exposed through the website / API |
|---|---|---|---|
| FC-01 | User & Account Management | Registration, sign-in, sessions, roles, identity | **Yes** |
| FC-02 | Menu Management | Public menu, categories, availability | **Yes, the public menu only.** Menu administration is back-end only |
| FC-03 | Order Management | Cart, quantities, totals, checkout and order submission, confirmation, order history; with FC-01, the customer dashboard (phases 3–9) | **Yes** (corrected in D3; previously listed without an FC ID) |
| FC-04 | Payment Management | Simulated card payment, retry, receipt | **Yes, the customer payment flow.** Staff payment operations (e.g. pending-payment resolution) are back-end only |
| FC-05 | Inventory Management | None (staff function) | **No** (back-end module, no route) |
| FC-06 | Workspace Reservation | None (described on the landing page only) | **No** (no code in the repository; out of prototype scope) |
| FC-07 | Event Management | None | **No** (no code in the repository; out of prototype scope) |
| FC-08 | Loyalty Management | None (not part of the implemented journey) | **No** (back-end module, no route) |
| FC-09 | Employee Management | None (staff roles exist in FC-01 and are restricted, TC-16) | **No** (no code in the repository; out of prototype scope) |
| FC-10 | Reporting & Analytics | None (a revenue summary exists only as a back-end FC-04 service operation) | **No** (no reporting module or route; out of prototype scope) |

## 7. Alternative paths and error handling

| Situation | Where | System behaviour | Test cases |
|---|---|---|---|
| Visitor tries a customer operation | Menu *Add to cart*, protected pages | Redirect to sign-in with a safe `next`; return afterwards; nothing sent before sign-in | TC-03, TC-05 |
| Invalid registration or sign-in input | Login | Field errors before sending; duplicate e-mail on its field; generic message for a wrong password | TC-01, TC-02 |
| Session expired | Any signed-in page | Expired token refused (401); "Your session has ended"; return to the requested page after signing in | TC-03 |
| Open-redirect attempt in `next` | Login | Unsafe destinations ignored; the dashboard opens instead | TC-03 |
| Staff account | Dashboard, cart, checkout, orders | An explanation without a retry; every customer endpoint 403 | TC-16 |
| Item unavailable | Menu, cart, checkout | Not offered on the menu; card marked unavailable if it changes after loading; flagged in the cart and excluded from the subtotal; checkout blocked (409) | TC-08, TC-19 |
| Invalid quantity or limit | Cart | 100, −1 and text refused without a request; + disabled at 99 | TC-06 |
| Clearing the cart | Cart | Confirmation dialog; cancelling sends nothing | TC-07 |
| Empty cart | Cart, checkout | Checkout disabled with the reason; server refuses (409) | TC-08 |
| Double click or repeated submission | Login, menu, cart, checkout | One request; checkout idempotent by key | TC-02, TC-05, TC-06, TC-09, TC-13 |
| Lost response or refresh during checkout | Checkout | *Finish my checkout* with the same key returns the same order; never a duplicate | TC-13 |
| Payment declined | Payment, confirmation | Order kept as `AWAITING_PAYMENT`; *Try payment again* on the same order | TC-11 |
| Payment outcome unknown | Payment, confirmation, history | `PAYMENT_PENDING`; no automatic retry and no retry offered; read-only *Check status again* | TC-12 |
| Another customer's order | Confirmation | "Order not found"; 404 from the API | TC-15 |
| Network or server failure | Every page | Error state with *Try again*; never shown as success | TC-18 |
| Application restart | Any signed-in page | Data persists; old session refused; sign in again | TC-17 |

## 8. Functional test traceability

### 8.1 Journey phases

| Phase | Screen | Endpoints | Functional component | Test cases |
|---|---|---|---|---|
| 1 Landing page | `index.html` | `GET /api/menu` | FC-02 | TC-04, TC-18, TC-20 |
| 2 Registration / login | `login.html` | `POST /api/accounts`, `POST /api/auth/login`, `POST /api/auth/logout`, `GET /api/me` | FC-01 | TC-01, TC-02, TC-03, TC-17, TC-20 |
| 3 Dashboard | `dashboard.html` | `GET /api/dashboard` | FC-01, FC-03 | TC-14, TC-16, TC-20 |
| 4 Menu | `menu.html` | `GET /api/menu`, `POST /api/cart/items` | FC-02, FC-03 | TC-04, TC-05, TC-19, TC-20 |
| 5 Cart | `cart.html` | `GET /api/cart`, `PUT` / `DELETE /api/cart/items/{menuItemId}`, `DELETE /api/cart` | FC-03, FC-02 | TC-05, TC-06, TC-07, TC-08, TC-19 |
| 6 Checkout | `checkout.html` | `GET /api/cart`, `POST /api/checkout` | FC-03, FC-04 | TC-08, TC-13, TC-19, TC-20 |
| 7 Payment | `checkout.html` | `POST /api/checkout` | FC-04 | TC-09, TC-11, TC-12, TC-13 |
| 8 Order confirmation | `order.html` | `GET /api/orders/{orderId}`, `POST /api/orders/{orderId}/payment` | FC-03, FC-04 | TC-10, TC-11, TC-12, TC-15 |
| 9 Order history | `orders.html` | `GET /api/orders` | FC-03 | TC-14, TC-15, TC-17, TC-20 |

### 8.2 Test cases

| Test case | Title | Journey phases | Result |
|---|---|---|---|
| TC-01 | Customer registration | 2 | Pass |
| TC-02 | Customer login and logout | 2 | Pass |
| TC-03 | Authentication and expired sessions | 2 (all signed-in phases) | Pass |
| TC-04 | Menu browsing and filtering | 1, 4 | Pass |
| TC-05 | Adding products to the cart | 4, 5 | Pass |
| TC-06 | Updating item quantities | 5 | Pass |
| TC-07 | Removing items and clearing the cart | 5 | Pass |
| TC-08 | Checkout eligibility and validation | 5, 6 | Pass |
| TC-09 | Successful payment | 7 | Pass |
| TC-10 | Order confirmation and receipt | 8 | Pass |
| TC-11 | Declined payment and retry | 7, 8 | Pass |
| TC-12 | Unknown payment outcome | 7, 8 | Pass |
| TC-13 | Interrupted checkout and idempotent recovery | 6, 7 | Pass |
| TC-14 | Order history and dashboard consistency | 3, 9 | Pass |
| TC-15 | Customer data isolation | 8, 9 (all customer phases) | Pass |
| TC-16 | Staff authorization restrictions | 3 (all customer phases) | Pass |
| TC-17 | Persistence across sessions | 2, 9 | Pass |
| TC-18 | Invalid inputs and error handling | 1–9 | Pass |
| TC-19 | Unavailable menu items | 4, 5, 6 | Pass |
| TC-20 | Complete end-to-end customer journey | 1–9 | Pass |

Every journey phase is covered by at least three test cases, and every test case maps to at least one phase. The
detailed procedures and evidence are in [`DELIVERABLE-5-FUNCTIONAL-TESTING.md`](DELIVERABLE-5-FUNCTIONAL-TESTING.md)
§4 and [`test-evidence/functional-test-results.md`](test-evidence/functional-test-results.md).

## 9. Scope limitations

### 9.1 Touchpoints not implemented in the prototype

These touchpoints belong to the wider Muse Café system but are **not** part of the implemented customer journey.
They appear in the diagrams only as grey, dashed elements.

| Touchpoint | Status in the repository |
|---|---|
| Order collection at the counter | No pickup or collection step exists; the journey ends when the order is paid. Since D2 (presentation correction P-4) the landing page says so: "In-café pickup isn't part of this prototype" |
| Staff order handling (preparing, ready, collected) | Not implemented. `OrderStatus` has only `AWAITING_PAYMENT`, `PAYMENT_PENDING` and `PAID`; staff handling is documented as out of scope |
| Resolution of pending payments | A staff service operation (`PaymentService.resolvePendingCardPayment`) with no HTTP endpoint. Customers see an explanation (L-04) |
| Staff and management screens | None. Staff accounts are recognised and restricted (TC-16); there is no staff interface (L-07) |
| Creative workspace reservation | Described on the landing page ("Creative workspace" feature card) only, which since D2 (P-4) states that workspace booking isn't part of this online prototype. No workspace or reservation code exists in this repository |
| Loyalty (FC-08) | A back-end module (`com.musecafe.loyalty`), not routed over HTTP and not shown to customers |
| Inventory (FC-05) | A back-end module (`com.musecafe.inventory`), not routed over HTTP |
| Menu administration (FC-02) | Back-end operations only; the website shows the public menu |
| Real card payments | Simulated processor only; card numbers are refused (L-08) |

### 9.2 Characteristics of the implemented journey

These are documented in [`test-evidence/known-limitations.md`](test-evidence/known-limitations.md):

* sessions last 30 minutes, are held in memory and are lost when the application restarts (L-03);
* checkout recovery works within the same browser tab (L-05);
* the menu omits unavailable items rather than listing them as unavailable (L-06);
* order history has no paging or filtering (L-09);
* times are shown without a time zone (L-10);
* browser verification covered Chromium at three emulated sizes (L-02).

### 9.3 Basis of this document

This journey map reflects the prototype at commit `66ba1bd` on `phase-3-frontend`. It describes implemented and
automatically verified behaviour. The six optional manual test scripts (M-01 to M-06) have not been executed, and
no manual observations are reported here. *(Update, Milestone 6, 2026-12-09: the six scripts were executed by automated browser execution in GitHub Actions run #52, 6 of 6 passed; see [`test-evidence/supplementary/`](test-evidence/supplementary/README.md). They remain supplementary to TC-01–TC-20, and no test has been executed manually.)* *(Update, 8 Dec 2026: Jada Rivera executed parts of M-01 and M-03–M-06 manually in Safari on macOS; M-02 was not executed manually. One defect, DEF-M-01, was found. See [`test-evidence/manual-safari/`](test-evidence/manual-safari/README.md).)*

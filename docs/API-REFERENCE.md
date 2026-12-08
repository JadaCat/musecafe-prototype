# Muse Café — Backend API Reference (Milestone 2)

The JSON API behind the customer journey **Login → Dashboard → Menu → Cart → Checkout → Order Confirmation**.
Branch `phase-2-backend`. Every example below was produced by the packaged application (sample menu, throwaway
database); identifiers and times will differ.

## Conventions

| Topic | Rule |
|---|---|
| Base path | `/api` (plus `GET /health` outside it). Same origin as the website (see `FRONTEND-INTEGRATION.md`). |
| Request body | One **flat** JSON object (`Content-Type: application/json`); values are strings, numbers, booleans or `null`. Nested objects or arrays → 400; other content types → 415; bodies over 64 KB → 413. Form posts (`application/x-www-form-urlencoded`) and query parameters are also accepted. |
| Path variables | Always win over body or query values with the same name. |
| Authentication | `Authorization: Bearer <token>` from `POST /api/auth/login`. No cookies (so no CSRF). |
| Success envelope | `{"data": …}`; `201` responses carry `{"data": {"id": "…"}}`. |
| Error envelope | `{"error": {"status": 409, "message": "…"}}`. A `401` also carries `WWW-Authenticate: Bearer`; a `405` carries `Allow`. |
| Money | Always a JSON **string** with exactly two decimals, for example `"4.50"` (never a binary number). |
| Identifiers | UUID strings. |
| Times | ISO-8601 local date-time of the server, **without a zone**, for example `"2026-11-24T03:44:20.856745906"`. |
| Enums | Strings: roles `CUSTOMER`, `BARISTA`, `MANAGER`, `ADMINISTRATOR`; order status `AWAITING_PAYMENT`, `PAYMENT_PENDING`, `PAID`; payment status `PENDING`, `COMPLETED`, `FAILED`, `VOIDED`, `PARTIALLY_REFUNDED`, `REFUNDED`. |

### Status codes

| Code | Meaning |
|---|---|
| 200 | OK (also for a checkout whose payment was declined or is pending: read `status` and `payment`) |
| 201 | Created (registration) |
| 400 | Invalid input: missing or malformed field, quantity out of range, missing `Idempotency-Key`, card number instead of a token, duplicate e-mail |
| 401 | Not signed in: no token, unknown, expired or logged-out token; wrong login credentials |
| 403 | Signed in, but not allowed (for example a staff account on a customer endpoint) |
| 404 | Unknown route, or a resource that does not exist **or belongs to another customer** |
| 405 | Known path, wrong method |
| 409 | The current state forbids it: unavailable item, empty cart, already paid, payment pending or in progress |
| 413 / 415 | Body too large / not JSON |
| 500 | Unexpected failure (generic message; details only in the server log) |

## Endpoints

| Method | Path | Access | Journey step |
|---|---|---|---|
| POST | `/api/accounts` | public | Registration |
| POST | `/api/auth/login` | public | Login |
| POST | `/api/auth/logout` | signed in | Logout |
| GET | `/api/me` | signed in | Login (who am I) |
| GET | `/api/dashboard` | customer | Dashboard |
| GET | `/api/menu` | public | Menu |
| GET | `/api/cart` | customer | Cart |
| POST | `/api/cart/items` | customer | Cart |
| PUT | `/api/cart/items/{menuItemId}` | customer | Cart |
| DELETE | `/api/cart/items/{menuItemId}` | customer | Cart |
| DELETE | `/api/cart` | customer | Cart |
| POST | `/api/checkout` | customer | Checkout |
| POST | `/api/orders/{orderId}/payment` | customer (owner) | Checkout (retry) |
| GET | `/api/orders/{orderId}` | customer (owner) | Order confirmation |
| GET | `/api/orders` | customer | Order history |
| GET | `/health` | public | Operations |

"Customer" means a valid session with the `CUSTOMER` role **and** a customer profile (registered through
`POST /api/accounts`); anything else is 401 (no session) or 403. The customer is always taken from the session: no
endpoint accepts a customer or cart id from the client.

---

### POST /api/accounts — register a customer

Body: `email`, `password` (required, non-blank), `firstName`, `lastName` (required), `phoneNumber` (optional).

```
HTTP 201
{"data":{"id":"096938c5-9359-48c0-b59a-8d703b967622"}}
```

The id is the account id. Errors: 400 `An account with this e-mail already exists`, 400 for a missing field.
Registration does not sign in; call login next.

### POST /api/auth/login

Body: `email`, `password`.

```
HTTP 200
{"data":{"token":"QtZxI8W7fuqblTuveayBlS_3L-8BGSgNo_NK0eSzJZ8","accountId":"096938c5-9359-48c0-b59a-8d703b967622",
 "roles":["CUSTOMER"],"expiresAt":"2026-11-24T04:14:20.498190395"}}
```

* The token is a random 256-bit value; send it as `Authorization: Bearer <token>`.
* Sessions last 30 minutes from login (`musecafe.session.duration`), are kept in memory and end on logout,
  deactivation, a role change or a server restart. There is no refresh: on any 401, sign in again.
* 401 `Invalid email or password` for an unknown e-mail, a wrong password and a deactivated account alike;
  400 `email and password are required`.

### POST /api/auth/logout

No body. `200 {"data":null}`; the token is invalid afterwards (401 everywhere).

### GET /api/me

```
{"data":{"accountId":"096938c5-…","customerId":"b678b470-afc0-4784-87ad-2074af0ecf74","email":"journey@example.com",
 "displayName":"Jules Journey","roles":["CUSTOMER"],"active":true,"customer":true}}
```

`customerId` is null and `customer` false for staff accounts.

### GET /api/dashboard

```
{"data":{
  "account":{"customerId":"b678b470-…","name":"Jules Journey","email":"journey@example.com"},
  "cart":{"cartId":null,"itemCount":0,"subtotal":"0.00","allItemsOrderable":true},
  "recentOrders":[{"orderId":"8ae49504-…","orderNumber":"MC-ORD-20261124-7EBD1999","status":"PAID","total":"16.00",
                   "placedAt":"2026-11-24T03:44:20.856745906","receiptNumber":"MC-20261124-5443A159"}]}}
```

* `cart` mirrors `GET /api/cart` (`cartId` null when there is no open cart; `subtotal` counts orderable lines only).
* `recentOrders`: the 5 most recent orders, newest first, each reconciled with its payments; `receiptNumber` is
  null unless the order is paid.

### GET /api/menu (public)

```
{"data":[{"menuItemId":"575b83a2-2daa-409a-a25f-48b70a721bfd","name":"Cappuccino","price":"4.50","categoryName":"Coffee",
          "orderable":true}, …]}
```

Only orderable items (available and not retired), ordered by category display order, then category name, then
item name. Group by `categoryName` in the returned order to show categories. A token is accepted but not needed.

### Cart

All cart endpoints return the **cart view**:

```
{"data":{"cartId":"b7327516-7216-435f-a352-1a9811aa8ca0",
  "items":[{"menuItemId":"575b83a2-…","name":"Cappuccino","categoryName":"Coffee","unitPrice":"4.50","quantity":2,
            "lineTotal":"9.00","orderable":true},
           {"menuItemId":"e1b408fd-…","name":"Butter Croissant","categoryName":"Bakery","unitPrice":"3.50","quantity":2,
            "lineTotal":"7.00","orderable":true}],
  "itemCount":4,"subtotal":"16.00","allItemsOrderable":true}}
```

* Prices are always the **current** menu prices; lines are in the order first added.
* A line whose item became unavailable or was retired stays, with `"orderable":false`; it is left out of
  `subtotal` and sets `allItemsOrderable` to false. Checkout refuses such a cart (409) until the line is removed.
* A customer has one open cart; it is created by the first addition and checked out by checkout.

| Request | Body | Notes / errors |
|---|---|---|
| `GET /api/cart` | — | An empty view (`cartId` null) when there is no cart; nothing is created |
| `POST /api/cart/items` | `menuItemId`, `quantity` (1–99, default 1) | Merged into an existing line (at most 99). 400 quantity; 404 unknown item; 409 unavailable or retired item |
| `PUT /api/cart/items/{menuItemId}` | `quantity` (0–99; 0 removes the line) | 404 not in the cart; 409 raising the quantity of an item that is no longer orderable (lowering is always allowed) |
| `DELETE /api/cart/items/{menuItemId}` | — | 404 not in the cart |
| `DELETE /api/cart` | — | Empties the cart (it stays open) |

### POST /api/checkout

Headers: `Idempotency-Key: <1–100 of A–Z a–z 0–9 . _ : ->` (required; only the header is read).
Body: `cardToken` (see *Payment simulation*).

```
HTTP 200
{"data":{"orderId":"8ae49504-195d-4e7d-9d77-8bc1fd7c4519","orderNumber":"MC-ORD-20261124-7EBD1999","status":"PAID",
  "items":[{"lineNumber":1,"menuItemId":"575b83a2-…","name":"Cappuccino","unitPrice":"4.50","quantity":2,"lineTotal":"9.00"},
           {"lineNumber":2,"menuItemId":"e1b408fd-…","name":"Butter Croissant","unitPrice":"3.50","quantity":2,"lineTotal":"7.00"}],
  "subtotal":"16.00","total":"16.00","placedAt":"2026-11-24T03:44:20.856745906","paidAt":"2026-11-24T03:44:20.870586893",
  "payment":{"paymentId":"6a232716-…","status":"COMPLETED","statusReason":null,"receiptNumber":"MC-20261124-5443A159",
             "attemptedAt":"2026-11-24T03:44:20.864705494","completedAt":"2026-11-24T03:44:20.870586893"},
  "canRetryPayment":false}}
```

* Creates the order from the cart (copying names and current prices; later menu changes never alter it), marks the
  cart checked out, then pays. No taxes or fees: `total` = `subtotal`.
* **Always 200 with the order** once it exists, whatever the payment outcome:

  | `status` | `payment.status` | `canRetryPayment` | What the website shows |
  |---|---|---|---|
  | `PAID` | `COMPLETED` | false | Confirmation with `payment.receiptNumber` |
  | `AWAITING_PAYMENT` | `FAILED` (`statusReason` "Declined (simulated)") | true | "Card declined", offer a retry |
  | `PAYMENT_PENDING` | `PENDING` | false | "Payment being confirmed" — do not retry |

* **Idempotent per (customer, key).** Repeating the request with the same key returns the same order and never
  creates a second order or payment (safe after a timeout or a double click). If the order exists but its payment
  never started (an interruption), the repeat starts it once. A repeat never retries a declined or pending payment.
  A new purchase needs a new key. Two identical requests at the same moment: one order, one payment; the other
  answers with the same order or 409 `… is already in progress`.
* Errors: 400 missing/invalid `Idempotency-Key`; 400 missing token or a card number; 409 `The cart is empty`;
  409 `These items are no longer available; remove them from the cart: …`.

### POST /api/orders/{orderId}/payment — retry a payment

Body: `cardToken`. Returns the order (as above). Only after a confirmed decline (or if no attempt was made).
409 `… has already been paid`; 409 `… has an unknown outcome and is being resolved; it cannot be retried yet`;
404 if it is not the customer's order.

### GET /api/orders/{orderId} — order confirmation

The order, as above, reconciled with its payments (a pending payment resolved meanwhile shows as `PAID`).
404 for a missing order and for another customer's order alike.

### GET /api/orders — order history

`{"data":[order, …]}`, newest first.

### GET /health

```
{"status":"UP","application":"musecafe-prototype","phase":"Milestone 2 - backend API for the customer journey",
 "timestamp":"2026-11-24T03:44:20.337348291"}
```

Not wrapped in the envelope (it is not under `/api`).

## Payment simulation

There is no real payment gateway. The simulated processor decides by card token:

| `cardToken` | Outcome |
|---|---|
| any token of 1–100 `A–Z a–z 0–9 _ -`, e.g. `tok_visa` | approved |
| `tok_decline` | declined |
| `tok_error` | no answer: outcome unknown, the order stays `PAYMENT_PENDING` |
| anything containing 12+ consecutive digits (spaces and dashes ignored) | **rejected with 400 before anything is recorded**: card numbers are never accepted, stored or logged |

A pending payment can only be resolved by staff (`PaymentService.resolvePendingCardPayment`), which has **no HTTP
endpoint yet**; once resolved, the order follows it automatically.

## Error messages the website will see

| Situation | Status | `error.message` |
|---|---|---|
| No / bad token | 401 | `Authentication required` |
| Wrong login | 401 | `Invalid email or password` |
| Staff on a customer endpoint | 403 | `Requires one of the roles [CUSTOMER]` |
| E-mail already registered | 400 | `An account with this e-mail already exists` |
| Quantity out of range | 400 | `Quantity must be between 1 and 99: 100` |
| No `Idempotency-Key` | 400 | `An Idempotency-Key header is required for checkout` |
| Card number sent | 400 | `Card numbers are not accepted; send a card token instead` |
| Unknown menu item | 404 | `MenuItem not found: <id>` |
| Unavailable item added | 409 | `Menu item is not available: <name>` |
| Empty cart at checkout | 409 | `The cart is empty` |
| Unavailable item at checkout | 409 | `These items are no longer available; remove them from the cart: <names>` |
| Retry on a paid order | 409 | `Order <number> has already been paid` |
| Retry while pending | 409 | `The payment for order <number> has an unknown outcome and is being resolved; it cannot be retried yet` |
| Unknown or foreign order | 404 | `Order not found: <id>` |

Messages are written for people, but they are a single string per error (no per-field list).

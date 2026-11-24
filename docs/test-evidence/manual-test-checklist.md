# Manual test checklist (Milestone 5)

These scripts are for a **human tester**. None of them has been executed: every result field below is intentionally
blank. Fill them in by hand while testing, and attach screenshots where useful.

## Set-up (once)

1. Build and start the application on a **throwaway database**, never `./data`:

```bash
mvn -DskipTests package
```

```bash
java -jar target/musecafe-prototype-0.1.0-SNAPSHOT.jar --server.port=8080 --spring.datasource.url=jdbc:h2:file:./target/manual-test/musecafe
```

For M-02 only, start the application with a short session instead (stop the first instance; same command plus):

```bash
java -jar target/musecafe-prototype-0.1.0-SNAPSHOT.jar --server.port=8080 --spring.datasource.url=jdbc:h2:file:./target/manual-test/musecafe --musecafe.session.duration=PT2M
```

2. Open `http://localhost:8080/` in a desktop browser. Note the browser and version below.
3. Use made-up test data only. The payment options are simulated; never enter real card details (the site has no
   card field).

| Tester | Date | Browser and version | Operating system | Application commit |
|---|---|---|---|---|
| | | | | |

---

## M-01 — Registration and login (TC-01, TC-02)

**Preconditions:** application running; signed out; an unused e-mail address.

| Step | Action | Expected result | Actual result | Pass/Fail |
|---|---|---|---|---|
| 1 | Open *Sign in* → *Create account*. Press *Create account* with the form empty | Each field shows an error; the cursor moves to the first invalid field; nothing is created | | |
| 2 | Enter a valid name, e-mail and an 8+ character password with a matching confirmation; press *Create account* | You are signed in and see "Welcome back, <first name>" on the dashboard | | |
| 3 | Press *Sign out* | The login page says "You have signed out of Muse Café." | | |
| 4 | Sign in with the right e-mail and a wrong password | "That e-mail and password don't match an account…"; the password field is emptied | | |
| 5 | Sign in with the correct password | The dashboard opens with your name in the header | | |
| 6 | Try to register the same e-mail again (in capitals) | "An account with this e-mail already exists…" on the e-mail field | | |

**Overall result:** ☐ Pass ☐ Fail  **Notes:**

---

## M-02 — Session expiration (TC-03)

**Preconditions:** application started with `--musecafe.session.duration=PT2M` (see set-up); a registered account.

| Step | Action | Expected result | Actual result | Pass/Fail |
|---|---|---|---|---|
| 1 | Sign in and open *Orders* | The order history (or "No orders yet") is shown | | |
| 2 | Do not sign out. Wait at least 2½ minutes without using the site | — | | |
| 3 | Reload the page or click *Dashboard* | You are sent to the login page with "Your session has ended" | | |
| 4 | Sign in again | You return to the page you were on | | |

**Overall result:** ☐ Pass ☐ Fail  **Notes:**

---

## M-03 — Successful checkout (TC-08, TC-09, TC-10)

**Preconditions:** signed in as a customer; empty cart.

| Step | Action | Expected result | Actual result | Pass/Fail |
|---|---|---|---|---|
| 1 | Open *Cart* | "Your cart is empty"; *Go to checkout* is disabled with a reason | | |
| 2 | Open *Menu*, add two different items, then *View cart* | Both items are listed with their prices; the subtotal equals the sum of the line totals | | |
| 3 | Raise one quantity with **+**; press *Go to checkout* | The checkout page lists the same items, quantities and total | | |
| 4 | Check the payment section | Three demonstration options, labelled as simulated; no card-number field | | |
| 5 | Choose *Approved payment*; press *Place order* once | "Thank you, your order is confirmed", with an order number, a receipt number, the items and the total | | |
| 6 | Open *Orders* | The same order is listed as Paid / Completed with the same total and receipt | | |

**Overall result:** ☐ Pass ☐ Fail  **Order number:** ____________  **Notes:**

---

## M-04 — Declined payment and retry (TC-11)

**Preconditions:** signed in; at least one item in the cart.

| Step | Action | Expected result | Actual result | Pass/Fail |
|---|---|---|---|---|
| 1 | Go to checkout; choose *Declined payment*; *Place order* | "Your payment was declined"; the order is saved; no receipt yet; a payment form is offered | | |
| 2 | Note the order number. Choose *Approved payment*; press *Try payment again* | "Thank you, your order is confirmed", with the **same** order number and a receipt | | |
| 3 | Open *Orders* | Only one order for this purchase, shown as Paid | | |

**Overall result:** ☐ Pass ☐ Fail  **Order number:** ____________  **Notes:**

---

## M-05 — Unknown payment outcome (TC-12)

**Preconditions:** signed in; at least one item in the cart.

| Step | Action | Expected result | Actual result | Pass/Fail |
|---|---|---|---|---|
| 1 | Go to checkout; choose *Unknown payment outcome*; *Place order* | "We're waiting to hear about your payment"; it says not to pay again and that staff resolution isn't available in the prototype | | |
| 2 | Look for a way to pay again | No payment form or retry button is offered | | |
| 3 | Press *Check status again* | The page refreshes and still shows the payment as pending | | |
| 4 | Open *Orders* | The order shows "Payment pending" and the note "Please don't pay again" | | |

**Overall result:** ☐ Pass ☐ Fail  **Notes:**

---

## M-06 — Complete customer journey (TC-20)

**Preconditions:** application on a fresh throwaway database; signed out.

| Step | Action | Expected result | Actual result | Pass/Fail |
|---|---|---|---|---|
| 1 | Open the home page; press *Sign in or create an account*; register | The dashboard greets you; empty cart; no orders | | |
| 2 | *Menu*: filter to one category, then *All items*; add three items | Filtering works without reloading; each addition is confirmed | | |
| 3 | *Cart*: change a quantity by typing a number and pressing Enter | The quantity and totals update | | |
| 4 | *Go to checkout* → *Approved payment* → *Place order* | The confirmation shows the order number, receipt, items and total | | |
| 5 | *Orders* → *View order* | The same order details and receipt | | |
| 6 | *Dashboard* | The order appears under *Recent orders*; the cart is empty | | |
| 7 | *Sign out*, then sign in again and open *Orders* | The order is still there, unchanged | | |
| 8 | Repeat steps 2–6 on a phone or a narrow browser window | Everything is usable; no sideways scrolling | | |

**Overall result:** ☐ Pass ☐ Fail  **Order number:** ____________  **Notes:**

# Manual test checklist (Milestone 5)

> **Execution record (Milestone 6, 2026-12-09).** These six scripts were executed step by step by automated
> browser execution (Playwright, Chromium) in GitHub Actions run #52: 6 of 6 scenarios passed. Results, one recorded
> script discrepancy (M-01 step 2) and screenshots are in [`supplementary/`](supplementary/README.md). Jada Rivera
> later executed parts of them manually in Safari on macOS (8 Dec 2026; M-02 not executed): see
> [`manual-safari/`](manual-safari/README.md). The blank forms below are kept as originally written.

Six short scripts for a **human tester**: M-01 to M-06, about 30–40 minutes in total.

**Status: not yet executed.** Every result field below is intentionally blank. Fill them in yourself as you test;
nothing here has been completed for you.

## How to record results

* Work on a copy of this file, or print it. Write in each **Actual result** cell what you actually saw (a few
  words is enough, e.g. "as expected", or what was different). Then write **Pass** or **Fail**.
* A step **passes** when what you see matches the **Expected result**. If anything differs, mark it **Fail** and
  describe it in *Notes*.
* Optional screenshots: save them as `M-0x-step-y.png` (e.g. `M-03-step-5.png`) and list them in *Notes*.
* Use made-up data only (e.g. `tester1@example.com`, password `coffee1234`). The site never asks for card details:
  the payment options are simulated.

---

## Part A — Start the application (once)

You need **Java 21** and **Maven**, plus a desktop browser (Chrome, Edge, Firefox or Safari).

1. **Open a terminal in the project folder** (`musecafe-prototype`), where `pom.xml` is.

2. **Check Java and Maven are installed.** The first command should report version 21; the second should print a
   Maven version.

   ```bash
   java -version
   ```

   ```bash
   mvn -version
   ```

3. **Build the application** (about a minute the first time):

   ```bash
   mvn -DskipTests package
   ```

   It should finish without errors and create `target/musecafe-prototype-0.1.0-SNAPSHOT.jar`.

4. **Start it on a fresh test database.** This keeps the real development database (`data/`) untouched:

   ```bash
   java -jar target/musecafe-prototype-0.1.0-SNAPSHOT.jar --spring.datasource.url=jdbc:h2:file:./target/manual-test/musecafe
   ```

   Wait until the terminal shows `Started MuseCafeApplication`. Leave this terminal open: the application runs
   until you stop it.

5. **Open the website:** `http://localhost:8080/` in your browser. You should see the Muse Café home page with three
   menu items.

**To stop the application:** click in its terminal and press **Ctrl+C**.

**To start again from an empty database:** stop it, delete the `target/manual-test` folder, and run step 4 again.

**If something goes wrong:**

* *"Port 8080 already in use"*: another copy is running. Stop it (Ctrl+C in its terminal), or add
  `--server.port=8081` to the command and use `http://localhost:8081/`.
* *The site suddenly asks you to sign in again:* the application was restarted, or the session timed out. Sign in
  again and continue.

### Record your set-up

| Tester | Date | Browser and version | Operating system | Commit (`git rev-parse --short HEAD`) |
|---|---|---|---|---|
| | | | | |

---

## M-01 — Registration and login (TC-01, TC-02)

**Start with:** the application running (Part A); not signed in.

| Step | Action | Expected result | Actual result | Pass/Fail |
|---|---|---|---|---|
| 1 | Click **Sign in** (top right), then the **Create account** tab. Click **Create account** without filling anything in | Each field shows a red error message; the cursor jumps to the first field; no account is created | | |
| 2 | Fill in first name, last name, an e-mail (e.g. `tester1@example.com`), password `coffee1234` twice. Click **Create account** | You are signed in automatically and see "Welcome back, <your first name>" on the dashboard | | |
| 3 | Click **Sign out** (top right; on a phone, open the ☰ menu first) | The sign-in page shows "You have signed out of Muse Café." | | |
| 4 | Sign in with the same e-mail and a **wrong** password | "That e-mail and password don't match an account…"; the password box is emptied | | |
| 5 | Sign in with the **correct** password | The dashboard opens and the header says "Hello, <your name>" | | |
| 6 | Sign out. On **Create account**, register the **same e-mail again** written in capitals (e.g. `TESTER1@EXAMPLE.COM`) | "An account with this e-mail already exists…" appears under the e-mail field; no second account | | |

**Overall M-01:** ☐ Pass ☐ Fail  **Notes:**

---

## M-02 — Session expiration (TC-03)

This script needs a **short session** (2 minutes), so restart the application first.

1. Stop the application (Ctrl+C in its terminal).
2. Start it again with a 2-minute session. The account from M-01 is kept, because the same database is used:

```bash
java -jar target/musecafe-prototype-0.1.0-SNAPSHOT.jar --spring.datasource.url=jdbc:h2:file:./target/manual-test/musecafe --musecafe.session.duration=PT2M
```

| Step | Action | Expected result | Actual result | Pass/Fail |
|---|---|---|---|---|
| 1 | Refresh the browser and sign in (the restart signed you out). Click **Orders** | The order history page opens (it may say "No orders yet") | | |
| 2 | **Do not sign out.** Leave the site untouched for at least **2½ minutes** (use a timer) | — | | |
| 3 | Click **Dashboard** (or refresh the page) | You are taken to the sign-in page with the message "Your session has ended" | | |
| 4 | Sign in again | You return to the page you were trying to open | | |

**After M-02:** stop the application and start it again **without** the short session (the Part A step 4 command),
so the next scripts aren't interrupted.

**Overall M-02:** ☐ Pass ☐ Fail  **Notes:**

---

## M-03 — Successful checkout (TC-08, TC-09, TC-10)

**Start with:** signed in; an empty cart (the cart page says "Your cart is empty").

| Step | Action | Expected result | Actual result | Pass/Fail |
|---|---|---|---|---|
| 1 | Click **Cart** | "Your cart is empty"; the **Go to checkout** button is greyed out with a reason under it | | |
| 2 | Click **Menu**. Click **Add to cart** on two different items, then **View cart** | Both items are listed with their prices; the subtotal equals the line totals added together | | |
| 3 | Click **+** on one item, then **Go to checkout** | Checkout lists the same items, quantities and total as the cart | | |
| 4 | Look at the **Payment** section | Three options labelled as simulated (Approved / Declined / Unknown outcome); there is **no** card-number box | | |
| 5 | Choose **Approved payment** and click **Place order** once | "Thank you, your order is confirmed", with an order number, a receipt number, the items and the total | | |
| 6 | Click **Orders** | The same order appears as "Paid" / "Completed" with the same total and receipt number | | |

**Overall M-03:** ☐ Pass ☐ Fail  **Order number:** ____________  **Notes:**

---

## M-04 — Declined payment and retry (TC-11)

**Start with:** signed in; add one item from the **Menu**, then go to **Cart** → **Go to checkout**.

| Step | Action | Expected result | Actual result | Pass/Fail |
|---|---|---|---|---|
| 1 | Choose **Declined payment** and click **Place order** | "Your payment was declined"; the order is saved; the receipt says it is issued once paid; a payment form is shown | | |
| 2 | Write down the order number. Choose **Approved payment** and click **Try payment again** | "Thank you, your order is confirmed", with the **same** order number and now a receipt number | | |
| 3 | Click **Orders** | Only **one** order for this purchase, shown as "Paid" | | |

**Overall M-04:** ☐ Pass ☐ Fail  **Order number:** ____________  **Notes:**

---

## M-05 — Unknown payment outcome (TC-12)

**Start with:** signed in; add one item from the **Menu**, then go to **Cart** → **Go to checkout**.

| Step | Action | Expected result | Actual result | Pass/Fail |
|---|---|---|---|---|
| 1 | Choose **Unknown payment outcome** and click **Place order** | "We're waiting to hear about your payment"; it says not to pay again, and that staff resolution isn't available in this prototype | | |
| 2 | Look for a way to pay again | No payment form and no "Try payment again" button | | |
| 3 | Click **Check status again** | The page reloads and still shows the payment as pending | | |
| 4 | Click **Orders** | The order shows "Payment pending" with the note "Please don't pay again" | | |

**Overall M-05:** ☐ Pass ☐ Fail  **Notes:**

---

## M-06 — Complete customer journey (TC-20)

**Start with:** a fresh database. Stop the application, delete the `target/manual-test` folder, start it again (Part A
step 4), and make sure you are signed out.

| Step | Action | Expected result | Actual result | Pass/Fail |
|---|---|---|---|---|
| 1 | Open `http://localhost:8080/`. Click **Sign in or create an account** and register a new account | The dashboard greets you; empty cart; "No orders yet" | | |
| 2 | Click **Menu**. Click one category button (e.g. *Bakery*), then **All items**. Add three items | Only that category shows, without the page reloading; then everything again. Each addition is confirmed | | |
| 3 | Go to **Cart**. Click in one quantity box, type `3` and press **Enter** | The quantity and totals update; the change is confirmed at the top | | |
| 4 | **Go to checkout** → **Approved payment** → **Place order** | The confirmation shows an order number, a receipt number, the items and the total | | |
| 5 | Click **Orders**, then **View order** on that order | The same order details and receipt number | | |
| 6 | Click **Dashboard** | The order appears under *Recent orders*; the cart is empty | | |
| 7 | **Sign out**, sign in again, click **Orders** | The order is still there, unchanged | | |
| 8 | Make the browser window narrow (or open the site on a phone on the same network) and repeat steps 2–6 briefly | Everything is still usable; nothing needs sideways scrolling | | |

**Overall M-06:** ☐ Pass ☐ Fail  **Order number:** ____________  **Notes:**

---

## Summary (fill in at the end)

| Script | Test cases | Result (Pass/Fail) | Tester initials | Date |
|---|---|---|---|---|
| M-01 Registration and login | TC-01, TC-02 | | | |
| M-02 Session expiration | TC-03 | | | |
| M-03 Successful checkout | TC-08, TC-09, TC-10 | | | |
| M-04 Declined payment and retry | TC-11 | | | |
| M-05 Unknown payment outcome | TC-12 | | | |
| M-06 Complete customer journey | TC-20 | | | |

When you're finished, stop the application (Ctrl+C). You can delete `target/manual-test` afterwards; it holds only
test data.

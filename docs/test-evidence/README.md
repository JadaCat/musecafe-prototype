# Test evidence — Milestone 5 (CEN 4021 Deliverable 5)

Evidence from executing the 20-case functional test matrix ([`../FUNCTIONAL-TEST-MATRIX.md`](../FUNCTIONAL-TEST-MATRIX.md))
on 2026-11-24, branch `phase-3-frontend`. There are two executions:

* the **original execution** at baseline `79b330b` ([`logs/`](logs/)), which found defect DEF-T2-01;
* the **post-fix verification** after the approved correction to `pages/cart.js`
  ([`logs/post-fix/`](logs/post-fix/)).

| File | Contents |
|---|---|
| [`environment.md`](environment.md) | Date and times, OS, Java, Maven, Node, browser, commit, database configuration |
| [`automated-test-results.md`](automated-test-results.md) | Per-suite counts (tests, passed, failed, skipped) with log links |
| [`functional-test-results.md`](functional-test-results.md) | **The 20 test cases:** objective, preconditions, procedure, expected and actual results, status, evidence, execution type |
| [`known-limitations.md`](known-limitations.md) | Defect DEF-T2-01 (resolved: observation, root cause, correction, verification), known limitations L-01–L-10, test-coverage limitations C-01–C-06 |
| [`manual-test-checklist.md`](manual-test-checklist.md) | Six scenario scripts (M-01–M-06) as originally written, with blank forms |
| [`manual-safari/`](manual-safari/README.md) | **Milestone 6:** manual testing by Jada Rivera in Safari on macOS (8 Dec 2026): launcher, M-01, M-03–M-06 (partly), visual review, defect DEF-M-01 (fixed, re-tested in Safari 9 Dec 2026: 5/5); 31 + 7 screenshots |
| [`supplementary/`](supplementary/README.md) | **Milestone 6:** the six scenarios executed by automated browser execution (run #52, 6/6 passed), step results, screenshots |
| `logs/` | Execution output (see below) |
| `screenshots/` | 27 screenshots named by test ID, reduced in size for the repository |

## Results at a glance

| Suite | Original execution | Post-fix verification (final) |
|---|---|---|
| Java (`mvn -B clean test`) | 219 tests: 219 passed | 219 tests: 219 passed |
| JavaScript (`node --test`) | 140 tests: 140 passed | 140 tests: 140 passed |
| Browser (`tools/run-browser-tests.sh`, 9 suites) | 830 checks: 827 passed, **3 failed** (DEF-T2-01) | 845 checks (TC-06 regression checks added): **845 passed** |
| Functional test cases | 19 Pass, 1 Partially passed (TC-06) | **20 Pass** |

## Logs

| File | Produced by | Test IDs |
|---|---|---|
| `logs/java-maven-summary.txt` | `mvn -B clean test` (per-class Surefire summary) | All (Java level) |
| `logs/javascript-node-tests.txt` | `node --test --test-reporter=spec src/test/js/*.test.mjs` | All (unit level) |
| `logs/browser-runner-summary.txt` | `tools/run-browser-tests.sh` | All browser suites |
| `logs/browser-journey.log` | `journey.e2e.mjs` | TC-01, 02, 04–07, 09, 10, 14, 17, 20 |
| `logs/browser-site-audit.log` | `site-audit.e2e.mjs` | TC-03, 15, 16, 18 (and accessibility) |
| `logs/browser-auth-dashboard.log` | `auth-dashboard.e2e.mjs` | TC-01, 02, 03, 14 |
| `logs/browser-menu.log` | `menu.e2e.mjs` | TC-04, 05, 18, 19 |
| `logs/browser-cart.log` | `cart.e2e.mjs` | TC-06, 07, 08, 18, 19 |
| `logs/browser-checkout.log` | `checkout.e2e.mjs` | TC-08–13, 15, 19 |
| `logs/browser-orders.log` | `orders.e2e.mjs` | TC-12, 14, 18 |
| `logs/browser-coverage-gaps.log` | `coverage-gaps.e2e.mjs` (new in T2) | TC-01 (observation), 06, 14, 19 |
| `logs/browser-lifecycle.log` | `lifecycle.e2e.mjs` (new in T2) | TC-03 (genuine expiry), TC-17 (restart) |
| `logs/post-fix/*` | The same commands, rerun after the DEF-T2-01 correction | All (final results) |
| `logs/post-fix/browser-coverage-gaps-against-unfixed-code.log` | The extended TC-06 checks run against the original `cart.js` (7 FAILs), showing they detect the defect | TC-06 |

> **Audit note (Milestone 6 D5, 2026-12-08).** The per-suite browser logs named in this folder's documents
> (`logs/browser-<suite>.log`, `logs/post-fix/browser-<suite>.log` and
> `logs/post-fix/browser-coverage-gaps-against-unfixed-code.log`) were produced in the 2026-11-24 executions but were
> **never committed**: the repository's `*.log` ignore rule excluded them, and the original files no longer exist.
> The committed record of those executions is the runner summaries (`logs/browser-runner-summary.txt`, with the
> original `coverage-gaps 42/45` failure, and `logs/post-fix/browser-runner-summary.txt`), the Java and JavaScript
> summaries, the per-case results in `functional-test-results.md` and the 27 screenshots. The recorded results are
> unchanged. Later full browser logs of the same suites (not the original executions) are kept as the
> `browser-test-results` artifact of the manual GitHub Actions runs (#29, #33, #38, #40 and the final run on `main`).

## Screenshots

Each file is named `TC-<id>-<what it shows>-<size>.png` (desktop 1280 px wide; tablet 768; mobile shots are
iPhone 13 at half resolution). Screenshots per test ID: one for most cases; two for TC-04, TC-06, TC-14, TC-18 and TC-19; three for TC-08 and
TC-20. **None for TC-15 and TC-16:** their evidence is the checks in `logs/browser-site-audit.log` (API status codes
and "Order not found" or staff explanations), which a screenshot would not add to.
Most come from the original execution. Files ending in `-post-fix-run` come from the post-fix verification, where
the original capture cut off the relevant part (TC-08, TC-18); `TC-06-cart-at-99-after-fix-desktop.png` shows the
fix. TC-06 has two screenshots:
`TC-06-DEF-T2-01-before-fix-desktop.png` (+ wrongly enabled at 99) and `TC-06-cart-at-99-after-fix-desktop.png`
(+ disabled).

## Reproducing

```bash
mvn -B clean test
```

```bash
node --test src/test/js/*.test.mjs
```

```bash
tools/run-browser-tests.sh
```

The browser runner builds the jar, uses throwaway databases under `target/` (never `./data`) and needs Playwright with
Chromium. Raw logs and full-size screenshots are written to `target/browser-tests/`. They are not committed; this
folder holds the curated copies.

**Not included on purpose:** database files, the full Maven console output, session tokens and full-size
screenshots. The logs contain only made-up `@example.com` test accounts and order numbers from the disposable
database.

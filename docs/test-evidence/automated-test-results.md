# Automated test results (Milestone 5, Phase T2)

> **Audit note (Milestone 6 D5, 2026-12-08).** The per-suite browser logs named in this folder's documents
> (`logs/browser-<suite>.log`, `logs/post-fix/browser-<suite>.log` and
> `logs/post-fix/browser-coverage-gaps-against-unfixed-code.log`) were produced in the 2026-11-24 executions but were
> **never committed**: the repository's `*.log` ignore rule excluded them, and the original files no longer exist.
> The committed record of those executions is the runner summaries (`logs/browser-runner-summary.txt`, with the
> original `coverage-gaps 42/45` failure, and `logs/post-fix/browser-runner-summary.txt`), the Java and JavaScript
> summaries, the per-case results in `functional-test-results.md` and the 27 screenshots. The recorded results are
> unchanged. Later full browser logs of the same suites (not the original executions) are kept as the
> `browser-test-results` artifact of the manual GitHub Actions runs (#29, #33, #38, #40 and the final run on `main`).

These results are from runs on 2026-11-24, in the environment described in [`environment.md`](environment.md). They
are actual results from this execution, not copied from earlier reports. Two executions are recorded:

* the **original execution**, which found DEF-T2-01;
* the **post-fix verification** after its approved correction.

## Post-fix verification (final results)

Run on 2026-11-24, 18:04–18:09 UTC, after the DEF-T2-01 correction (`src/main/resources/static/js/pages/cart.js`).
Logs are in [`logs/post-fix/`](logs/post-fix/).

| Suite | Tests / checks | Passed | Failed | Skipped | Log |
|---|---|---|---|---|---|
| Java (`mvn -B clean test`) | 219 tests in 42 classes | 219 | 0 | 0 | [`logs/post-fix/java-maven-summary.txt`](logs/post-fix/java-maven-summary.txt) |
| JavaScript unit (`node --test`) | 140 tests in 14 files | 140 | 0 | 0 | [`logs/post-fix/javascript-node-tests.txt`](logs/post-fix/javascript-node-tests.txt) |
| Browser: journey, site audit, auth-dashboard, menu, cart, checkout, orders | 63 + 129 + 100 + 131 + 138 + 123 + 87 = 771 | 771 | 0 | 0 | `logs/post-fix/browser-<suite>.log` |
| Browser: coverage gaps (TC-06 extended with DEF-T2-01 regression checks) | 60 | 60 | 0 | 0 | [`logs/post-fix/browser-coverage-gaps.log`](logs/post-fix/browser-coverage-gaps.log) |
| Browser: lifecycle | 14 | 14 | 0 | 0 | [`logs/post-fix/browser-lifecycle.log`](logs/post-fix/browser-lifecycle.log) |
| **Browser total** | **845 checks** | **845** | **0** | 0 | [`logs/post-fix/browser-runner-summary.txt`](logs/post-fix/browser-runner-summary.txt) (runner exit 0) |

**Regression check validity:** the same coverage-gaps suite, run against the original `cart.js`, failed 7 checks
(53/60) ([`logs/post-fix/browser-coverage-gaps-against-unfixed-code.log`](logs/post-fix/browser-coverage-gaps-against-unfixed-code.log)).

## Original execution (kept as recorded)

Run on 2026-11-24, 17:46–17:51 UTC, application at `79b330b`. Logs are in [`logs/`](logs/).

| Suite | Command | Tests / checks | Passed | Failed | Skipped | Log |
|---|---|---|---|---|---|---|
| Java (JUnit 5, Spring Boot) | `mvn -B clean test` | 219 tests in 42 classes | 219 | 0 | 0 | [`logs/java-maven-summary.txt`](logs/java-maven-summary.txt) |
| JavaScript unit (Node) | `node --test src/test/js/*.test.mjs` | 140 tests in 14 files | 140 | 0 | 0 | [`logs/javascript-node-tests.txt`](logs/javascript-node-tests.txt) |
| Browser: full journey | `tools/run-browser-tests.sh` (all suites in one run) | 63 checks | 63 | 0 | 0 | [`logs/browser-journey.log`](logs/browser-journey.log) |
| Browser: site audit | 〃 | 129 | 129 | 0 | 0 | [`logs/browser-site-audit.log`](logs/browser-site-audit.log) |
| Browser: login, registration, dashboard | 〃 | 100 | 100 | 0 | 0 | [`logs/browser-auth-dashboard.log`](logs/browser-auth-dashboard.log) |
| Browser: menu | 〃 | 131 | 131 | 0 | 0 | [`logs/browser-menu.log`](logs/browser-menu.log) |
| Browser: cart | 〃 | 138 | 138 | 0 | 0 | [`logs/browser-cart.log`](logs/browser-cart.log) |
| Browser: checkout and payment | 〃 | 123 | 123 | 0 | 0 | [`logs/browser-checkout.log`](logs/browser-checkout.log) |
| Browser: order history | 〃 | 87 | 87 | 0 | 0 | [`logs/browser-orders.log`](logs/browser-orders.log) |
| Browser: coverage gaps (new in T2) | 〃 | 45 | 42 | **3** | 0 | [`logs/browser-coverage-gaps.log`](logs/browser-coverage-gaps.log) |
| Browser: lifecycle (new in T2) | 〃 (starts its own application) | 14 | 14 | 0 | 0 | [`logs/browser-lifecycle.log`](logs/browser-lifecycle.log) |
| **Browser total** | | **830 checks** | **827** | **3** | 0 | [`logs/browser-runner-summary.txt`](logs/browser-runner-summary.txt) |

**The 3 failed checks** are the same check at the three screen sizes:
`TC-06 …: + is disabled at 99 after typing 99 [DEF-T2-01]`. They record a real user-interface defect: the + button
stays enabled after a typed update to the maximum. The quantity limit itself held in every case; see
[`functional-test-results.md`](functional-test-results.md) (TC-06) and [`known-limitations.md`](known-limitations.md)
(DEF-T2-01). Because of them the runner exits non-zero. The failure is shown as it occurred and has not been
suppressed. The defect was then fixed; see *Post-fix verification* above.

## What the runs do not include

* GitHub Actions runs only the Java and Node suites (no browser in CI).
* Browser checks run in Chromium only.

The full Maven output (application logs) and the raw screenshots are not committed. A per-class Surefire summary and
a selection of screenshots are.

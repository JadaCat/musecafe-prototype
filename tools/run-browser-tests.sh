#!/usr/bin/env bash
# Runs every Playwright browser test against the packaged application on a throwaway database.
#
#   tools/run-browser-tests.sh            # all suites
#   tools/run-browser-tests.sh journey    # one or more suites by name (journey, site-audit, auth-dashboard,
#                                         # menu, cart, checkout, orders, coverage-gaps, lifecycle, demo, supplementary,
#                                         # defm01)
#
# "demo" is the scripted prototype demonstration (docs/DELIVERABLE-5-PROTOTYPE-DEMO.md). It runs first, on the
# untouched sample menu (other suites change item availability), and changes only its own customer's data.
#
# "lifecycle" starts and stops its own copy of the application (port 18081, its own throwaway database) because it
# tests session expiry and a restart. "supplementary" (scenarios M-01 to M-06) does the same on port 18082 with its
# own throwaway database. Every other suite uses the application started here.
#
# Needs Java 21, Maven, Node.js 18+ and Playwright with Chromium (resolvable by `require("playwright")`).
# The database lives under target/browser-tests/ and is deleted first; the development database (./data) is never
# used. Screenshots and logs go to target/browser-tests/.
set -euo pipefail
cd "$(dirname "$0")/.."

PORT="${PORT:-18080}"
OUT="target/browser-tests"
SUITES=("$@")
if [ ${#SUITES[@]} -eq 0 ]; then
    SUITES=(demo journey site-audit auth-dashboard menu cart checkout orders coverage-gaps lifecycle supplementary defm01)
fi

H2_JAR="$(ls ~/.m2/repository/com/h2database/h2/*/h2-*.jar 2>/dev/null | grep -v sources | sort | tail -1)"
if [ -z "$H2_JAR" ]; then echo "H2 jar not found in ~/.m2 (run mvn package first)"; exit 2; fi

mvn -q -B -DskipTests package
rm -rf "$OUT" && mkdir -p "$OUT/shots"
DB_URL="jdbc:h2:file:$PWD/$OUT/musecafe;AUTO_SERVER=TRUE"

java -jar target/musecafe-prototype-0.1.0-SNAPSHOT.jar --server.port="$PORT" "--spring.datasource.url=$DB_URL" > "$OUT/app.log" 2>&1 &
APP_PID=$!
trap 'kill $APP_PID 2>/dev/null || true' EXIT
for _ in $(seq 1 90); do
    if curl -s --noproxy '*' -o /dev/null "http://localhost:$PORT/health"; then break; fi
    sleep 1
done

export BASE_URL="http://localhost:$PORT" SCREENSHOT_DIR="$OUT/shots" H2_JAR DB_URL
FAILED=0
for suite in "${SUITES[@]}"; do
    if node "src/test/browser/$suite.e2e.mjs" > "$OUT/$suite.log" 2>&1; then
        echo "PASS  $suite: $(grep -E 'checks passed' "$OUT/$suite.log")"
    else
        echo "FAIL  $suite: $(grep -E 'checks passed' "$OUT/$suite.log" || echo 'did not finish') (see $OUT/$suite.log)"
        FAILED=1
    fi
done
exit $FAILED

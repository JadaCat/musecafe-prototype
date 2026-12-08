#!/bin/bash
# Muse Café demonstration launcher for macOS (CEN 4021 Deliverable 5, presentation recording).
#
# Double-click this file in Finder. It starts the packaged prototype (musecafe-prototype.jar, in this folder) on its
# own demonstration database in this folder (demo-database/) and opens the website in the default browser.
# It never opens the development database (./data in the project folder). Close the Terminal window to stop.
#
# Needs Java 21 or newer. Nothing else (no Maven, no project checkout).
#
# Used by CI with MUSECAFE_LAUNCHER_TEST=1 and MUSECAFE_LAUNCHER_MODE=fresh|resume: no dialogs, no browser, and the
# application is stopped as soon as it answers.
# Written for the bash 3.2 that ships with macOS.
set -u

DIR="$(cd "$(dirname "$0")" && pwd)"
JAR="$DIR/musecafe-prototype.jar"
DB_DIR="$DIR/demo-database"
LOG="$DIR/muse-cafe-demo.log"
TEST_MODE="${MUSECAFE_LAUNCHER_TEST:-}"
MODE="${MUSECAFE_LAUNCHER_MODE:-}"
TITLE="Muse Café demo"

pause_and_exit() {
    if [ -z "$TEST_MODE" ]; then
        echo
        read -r -p "Press Return to close this window. " _ || true
    fi
    exit "$1"
}

alert() { # message
    echo "$1"
    [ -n "$TEST_MODE" ] && return 0
    osascript - "$TITLE" "$1" >/dev/null 2>&1 <<'AS' || true
on run argv
    display alert (item 1 of argv) message (item 2 of argv) as critical
end run
AS
}

fail() { alert "$1"; pause_and_exit 1; }

java_major() { # path to java -> major version number, empty if it does not run
    "$1" -version 2>&1 | awk -F'"' '/version/ {print $2; exit}' | awk -F. '{ if ($1 == "1") print $2; else print $1 }'
}

find_java() {
    local candidates="" c v
    [ -n "${JAVA_HOME:-}" ] && candidates="$JAVA_HOME/bin/java"
    if [ -x /usr/libexec/java_home ]; then
        c="$(/usr/libexec/java_home -v 21+ 2>/dev/null || /usr/libexec/java_home -v 21 2>/dev/null || true)"
        [ -n "$c" ] && candidates="$candidates
$c/bin/java"
    fi
    c="$(command -v java 2>/dev/null || true)"
    [ -n "$c" ] && candidates="$candidates
$c"
    echo "$candidates" | while IFS= read -r c; do
        [ -n "$c" ] && [ -x "$c" ] || continue
        v="$(java_major "$c")"
        case "$v" in ''|*[!0-9]*) continue ;; esac
        if [ "$v" -ge 21 ]; then echo "$c"; break; fi
    done
}

# Kept as a function so the here-document is not inside $( ), which the bash 3.2 shipped with macOS parses poorly.
ask_mode() {
    osascript - "$TITLE" 2>/dev/null <<'AS'
on run argv
    set r to display dialog "Start a fresh demonstration (empty database with the sample menu, use this before recording) or resume with the accounts and orders from last time?" with title (item 1 of argv) buttons {"Cancel", "Resume", "Start fresh"} default button "Start fresh" cancel button "Cancel" with icon note
    return button returned of r
end run
AS
}

port_busy() { (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null; }

is_muse_cafe() { curl -s --max-time 2 "http://localhost:$1/health" 2>/dev/null | grep -q '"musecafe-prototype"'; }

echo "Muse Café demonstration launcher"
echo "Folder: $DIR"
echo

[ -f "$JAR" ] || fail "musecafe-prototype.jar is missing from this folder. Download the musecafe-demo-mac package again and keep all of its files together."

JAVA="$(find_java)"
if [ -z "$JAVA" ]; then
    echo "Java 21 or newer was not found."
    if [ -z "$TEST_MODE" ]; then
        osascript - "$TITLE" >/dev/null 2>&1 <<'AS' && open "https://adoptium.net/temurin/releases/?version=21&os=mac&package=jdk"
on run argv
    display dialog "Java 21 is needed to run the Muse Café prototype, and it isn't installed on this Mac." & return & return & "Install Eclipse Temurin 21 (the macOS .pkg installer), then double-click this launcher again." with title (item 1 of argv) buttons {"Close", "Open the download page"} default button "Open the download page" cancel button "Close" with icon caution
end run
AS
    fi
    pause_and_exit 1
fi
echo "Java: $JAVA (version $(java_major "$JAVA"))"

# Already running? Then just open it.
if port_busy 8080 && is_muse_cafe 8080; then
    echo "Muse Café is already running at http://localhost:8080/."
    [ -z "$TEST_MODE" ] && open "http://localhost:8080/"
    echo "This window can be closed; the application keeps running in its own window."
    pause_and_exit 0
fi

# Fresh start (empty demo database with the sample menu) or resume (keep accounts, carts and orders)?
if [ -z "$MODE" ]; then
    if [ -d "$DB_DIR" ]; then
        MODE="$(ask_mode)" || { echo "Cancelled."; exit 0; }
        case "$MODE" in "Resume") MODE=resume ;; *) MODE=fresh ;; esac
    else
        MODE=fresh
    fi
fi

if [ "$MODE" = "fresh" ]; then
    rm -rf "$DB_DIR"
    echo "Mode: fresh (new demonstration database)"
else
    echo "Mode: resume (existing demonstration database kept)"
fi
mkdir -p "$DB_DIR"

PORT=""
for p in 8080 8081 8082 8083 8084 8085; do
    if ! port_busy "$p"; then PORT="$p"; break; fi
done
[ -n "$PORT" ] || fail "Ports 8080 to 8085 are all in use by other programs. Quit them (or restart the Mac) and try again."
URL="http://localhost:$PORT/"

echo "Starting Muse Café on $URL ..."
cd "$DIR" || fail "Cannot open the launcher folder."
"$JAVA" -jar "$JAR" --server.port="$PORT" "--spring.datasource.url=jdbc:h2:file:$DB_DIR/musecafe" > "$LOG" 2>&1 &
APP_PID=$!
stop_app() {
    if kill -0 "$APP_PID" 2>/dev/null; then
        echo; echo "Stopping Muse Café ..."
        kill "$APP_PID" 2>/dev/null
        wait "$APP_PID" 2>/dev/null
    fi
}
trap stop_app EXIT
trap 'exit 130' INT TERM HUP

READY=""
for _ in $(seq 1 120); do
    if ! kill -0 "$APP_PID" 2>/dev/null; then break; fi
    if is_muse_cafe "$PORT"; then READY=1; break; fi
    sleep 1
done
if [ -z "$READY" ]; then
    echo "---- last lines of $LOG ----"; tail -n 25 "$LOG"
    fail "Muse Café did not start. The details are in muse-cafe-demo.log in this folder."
fi

if [ "$MODE" = "fresh" ] && ! grep -q "Sample menu loaded" "$LOG"; then
    fail "Muse Café started but the sample menu was not loaded. Close this window and start again with Start fresh."
fi

echo
echo "============================================================"
echo " Muse Café is running at $URL"
echo " Demonstration database: $DB_DIR"
echo " Keep this window open while recording."
echo " To stop: close this window (choose Terminate) or press Control-C."
echo "============================================================"

if [ -n "$TEST_MODE" ]; then
    echo "Test mode: the application answered; stopping."
    exit 0
fi
open "$URL"
wait "$APP_PID"
echo "Muse Café has stopped."
pause_and_exit 0

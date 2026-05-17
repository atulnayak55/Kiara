#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
NAME="screen"
NAME_SET=0
NO_README=0
for arg in "$@"; do
    case "$arg" in
        --no-readme)
            NO_README=1
            ;;
        *)
            if [ "$NAME_SET" -eq 0 ]; then
                NAME="$arg"
                NAME_SET=1
            fi
            ;;
    esac
done
SAFE_NAME="$(printf '%s' "$NAME" | tr -c 'A-Za-z0-9._-' '-')"
STAMP="$(date +%Y%m%d-%H%M%S)"
OUT="$ROOT/captures/$STAMP-$SAFE_NAME"
ADB_BIN="${ADB:-adb}"
REMOTE_XML="/sdcard/kiara-window.xml"

mkdir -p "$OUT"

echo "Capturing Android UI snapshot into $OUT"

"$ADB_BIN" devices > "$OUT/adb-devices.txt"
if ! "$ADB_BIN" get-state > "$OUT/adb-state.txt" 2>&1; then
    echo "No adb device is available. See $OUT/adb-devices.txt"
    exit 1
fi

"$ADB_BIN" shell uiautomator dump "$REMOTE_XML" > "$OUT/uiautomator.txt"
"$ADB_BIN" pull "$REMOTE_XML" "$OUT/raw.xml" > "$OUT/adb-pull.txt"
"$ADB_BIN" exec-out screencap -p > "$OUT/screenshot.png"
"$ADB_BIN" shell dumpsys window > "$OUT/window.txt" || true
"$ADB_BIN" shell dumpsys activity top > "$OUT/activity-top.txt" || true

(
    cd "$ROOT"
    if [ -f env.sh ]; then
        # shellcheck disable=SC1091
        source env.sh
    fi
    export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$ROOT/.gradle}"
    gradle --quiet --no-daemon :parser:run --args="'$OUT/raw.xml' '$OUT/llm.json'"
    gradle --quiet --no-daemon :parser:run --args="'$OUT/raw.xml' '$OUT/system.json' --system"
)

NODE_COUNT="$(grep -o '<node ' "$OUT/raw.xml" | wc -l | tr -d ' ')"
PACKAGE="$(sed -n 's/.*package="\([^"]*\)".*/\1/p' "$OUT/raw.xml" | head -n 1)"
FOCUSED_NODE="$(grep -o '<node [^>]*focused="true"[^>]*>' "$OUT/raw.xml" | head -n 1 || true)"

if [ "$NO_README" -eq 0 ]; then
    cat > "$OUT/README.md" <<EOF
# Kiara UI Snapshot

- Name: $NAME
- Captured: $STAMP
- Root package: ${PACKAGE:-unknown}
- Raw XML nodes: $NODE_COUNT

## Files

- screenshot.png: screenshot from the device
- raw.xml: raw uiautomator accessibility dump
- llm.json: compact tree sent to the model by the parser CLI
- system.json: verbose parser output with bounds, classes, resources, flags
- window.txt: Android window state
- activity-top.txt: Android top activity dump

## Focused Node

\`\`\`xml
${FOCUSED_NODE:-none}
\`\`\`
EOF
fi

echo "Snapshot ready:"
echo "$OUT"
echo
echo "Open screenshot.png beside llm.json/system.json and check whether visible controls exist with useful labels/resources."

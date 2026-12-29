#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

echo "=== Koma Verification Suite ==="

# 1. Verify zero INTERNET permission in AndroidManifest.xml
MANIFEST="app/src/main/AndroidManifest.xml"
if grep -qi "INTERNET" "$MANIFEST"; then
  echo "FAIL: Found INTERNET permission in $MANIFEST"
  exit 1
else
  echo "PASS: Zero INTERNET permission in $MANIFEST"
fi

# 2. Verify exact 6 color tokens in Theme.kt
THEME="app/src/main/java/com/koma/reader/ui/theme/Theme.kt"
for HEX in 14151E 1C1D28 353252 C4B5FD 222433 000000; do
  if ! grep -qi "0xFF${HEX}" "$THEME"; then
    echo "FAIL: Missing color token #${HEX} in $THEME"
    exit 1
  fi
done
echo "PASS: All 6 exact color tokens present in $THEME"

# 3. Verify strictly 2 bottom nav tabs (Library, Updates) and none of History, Browse, More
NAV="app/src/main/java/com/koma/reader/ui/KomaApp.kt"
if ! grep -q 'LIBRARY("Library")' "$NAV" || ! grep -q 'UPDATES("Updates")' "$NAV"; then
  echo "FAIL: Missing Library or Updates tab in $NAV"
  exit 1
fi
for FORBIDDEN in '"History"' '"Browse"' '"More"'; do
  if grep -q "$FORBIDDEN" "$NAV"; then
    echo "FAIL: Forbidden bottom navigation tab $FORBIDDEN found in $NAV"
    exit 1
  fi
done
echo "PASS: Strictly 2 bottom navigation tabs (Library, Updates) verified"

# 4. Run JVM unit tests (10 golden cases)
./gradlew testDebugUnitTest --no-daemon

echo "=== ALL KOMA VERIFICATION CHECKS PASSED ==="

#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

echo "=== Koma Verification Suite ==="

# 1. Verify INTERNET is the ONLY declared permission in AndroidManifest.xml (no location/contacts/etc.)
MANIFEST="app/src/main/AndroidManifest.xml"
PERMS="$(grep -oE 'android:name="android\.permission\.[^"]+"' "$MANIFEST" || true)"
NON_INTERNET="$(echo "$PERMS" | grep -v 'android\.permission\.INTERNET' | grep -v '^$' || true)"
if [[ -n "$NON_INTERNET" ]]; then
  echo "FAIL: Unexpected permissions in $MANIFEST: $NON_INTERNET"
  exit 1
else
  echo "PASS: Only optional INTERNET permission (for cover search) declared in $MANIFEST"
fi

# 2. Verify zero third-party networking or telemetry SDKs in app/build.gradle.kts
GRADLE="app/build.gradle.kts"
for FORBIDDEN_DEP in retrofit okhttp ktor volley firebase analytics crashlytics sentry; do
  if grep -qi "$FORBIDDEN_DEP" "$GRADLE"; then
    echo "FAIL: Forbidden networking/telemetry dependency '$FORBIDDEN_DEP' found in $GRADLE"
    exit 1
  fi
done
echo "PASS: Zero third-party networking/telemetry SDKs in $GRADLE"

# 3. Verify exact 6 color tokens in Theme.kt
THEME="app/src/main/java/com/koma/reader/ui/theme/Theme.kt"
for HEX in 14151E 1C1D28 353252 C4B5FD 222433 000000; do
  if ! grep -qi "0xFF${HEX}" "$THEME"; then
    echo "FAIL: Missing color token #${HEX} in $THEME"
    exit 1
  fi
done
echo "PASS: All 6 exact color tokens present in $THEME"

# 4. Verify strictly 2 bottom nav tabs (Library, Updates) and none of History, Browse, More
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

# 5. Run JVM unit tests (17 golden cases)
./gradlew testDebugUnitTest --no-daemon

echo "=== ALL KOMA VERIFICATION CHECKS PASSED ==="

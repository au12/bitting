#!/bin/bash
# Run inside the emulator by screens.yml: installs the debug app and its UI test, runs the test in light and dark,
# and gathers the screenshots, the app's debug log and logcat into apps/android/screens-out.
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=screens-out
rm -rf "$OUT" && mkdir -p "$OUT"
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c || true
status=0
for theme in no yes; do
  adb shell cmd uimode night "$theme"
  sleep 2
  # adb drops an empty argument and then misreads the rest, so the suffix is only passed for dark.
  suffix=""; args=""
  if [ "$theme" = yes ]; then suffix="-dark"; args="-e suffix -dark"; fi
  adb shell am instrument -w $args -e class com.au12.bitting.ScreensTest \
    com.au12.bitting.test/androidx.test.runner.AndroidJUnitRunner | tee "$OUT/instrument$suffix.txt"
  if ! grep -q "^OK (" "$OUT/instrument$suffix.txt"; then status=1; fi
done
adb shell cmd uimode night no
adb pull /sdcard/Android/data/com.au12.bitting/files/screens/. "$OUT/" || true
adb logcat -d > "$OUT/logcat.txt" || true
ls -la "$OUT"
exit $status

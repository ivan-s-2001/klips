#!/usr/bin/env bash
# Fail closed on actual Android emulator boot and instrumentation; no user device/media.
set -euo pipefail
export LC_ALL=C
adb wait-for-device
good=0
for attempt in $(seq 1 36); do
  if [[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]] &&
     adb shell service check activity | tr -d '\r' | grep -Fxq 'Service activity: found' &&
     adb shell service check package | tr -d '\r' | grep -Fxq 'Service package: found' &&
     adb shell am get-started-user-state 0 | tr -d '\r' | grep -Fxq RUNNING_UNLOCKED; then
    good=1; break
  fi
  sleep 5
done
if [[ "$good" != 1 ]]; then
  adb shell getprop sys.boot_completed
  adb shell service check activity
  adb shell service check package
  adb shell am get-started-user-state 0 || true
  echo 'Android system not ready; refusing false instrument success.' >&2
  exit 1
fi
test "$(adb shell getconf PAGE_SIZE | tr -d '\r')" = 4096
test "$(adb shell getprop ro.product.cpu.abi | tr -d '\r')" = x86_64
echo "ANDROID REAL x86_64 PAGE_SIZE=4096 system ready"
adb shell input keyevent 82
adb install -r -t receiver-test/build/outputs/apk/debug/receiver-test-debug.apk
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n app.falseheat.clips.x86audit/app.falseheat.clips.MainActivity | tee "$RUNNER_TEMP/x86-launch.txt"
grep -F 'Status: ok' "$RUNNER_TEMP/x86-launch.txt"
adb shell pm path app.falseheat.clips.x86audit | grep -F 'base.apk'
# Standalone launch used a disposable preflight APK; AGP may regenerate its debug signer.
# Only remove that exact package on this verified, fresh CI x86 emulator.
test "$(adb get-serialno | tr -d '\r')" = emulator-5554
adb uninstall app.falseheat.clips.x86audit | grep -Fx Success
if adb shell pm path app.falseheat.clips.x86audit | tr -d '\r' | grep -Fq 'base.apk'; then
  echo 'Disposable preflight app still installed' >&2
  exit 1
fi
echo 'Disposable x86 audit package removed; AGP will install app and instrumentation together'
# UTP installs exact built APK and actual instrumentation result must include all expected cases.
base=0
./gradlew --no-configuration-cache :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.falseheat.clips.EngineRuntimeTest,app.falseheat.clips.GalleryTest,app.falseheat.clips.LibraryUiTest || base=$?
python3 scripts/print-android-results.py --require || base=1
adb logcat -d -s KlipsSourceBackTest:E > "$RUNNER_TEMP/SOURCE-BACK-DIAGNOSTIC.txt" || true
echo "BASE_ANDROID_EXIT=$base"
# Second suite is separate: grant permission only to the disposable emulator app.
# Never alter any user device or stable package.
test "$(adb get-serialno | tr -d '\r')" = emulator-5554
for pkg in app.falseheat.clips.x86audit.test app.falseheat.clips.x86audit; do
  if adb shell pm path "$pkg" | tr -d '\r' | grep -Fq 'base.apk'; then adb uninstall "$pkg" | grep -Fx Success; fi
  if adb shell pm path "$pkg" | tr -d '\r' | grep -Fq 'base.apk'; then echo "Package not removed: $pkg"; exit 1; fi
done
# Run the ordered scenario first, then each case in a fresh installed
# disposable app/process. Preserve diagnostics for every invocation, even failure.
: > "$RUNNER_TEMP/NOTIFICATION-ANDROID-RESULTS.txt"
: > "$RUNNER_TEMP/NOTIFICATION-DIAGNOSTIC.txt"
class=app.falseheat.clips.NotificationShareTest
for method in quickShareCompletionThenCancelSequence quickShareReturnsProgressDeduplicatesAndUserTapOpensChooser quickShareCancelNotificationStopsActiveQueue; do
  for pkg in app.falseheat.clips.x86audit.test app.falseheat.clips.x86audit; do
    if adb shell pm path "$pkg" | tr -d '\r' | grep -Fq 'base.apk'; then adb uninstall "$pkg" | grep -Fx Success; fi
    if adb shell pm path "$pkg" | tr -d '\r' | grep -Fq 'base.apk'; then echo "Package not removed: $pkg"; exit 1; fi
  done
  adb install -r -t app/build/outputs/apk/debug/app-debug.apk
  adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
  adb shell pm grant app.falseheat.clips.x86audit android.permission.POST_NOTIFICATIONS
  adb shell cmd statusbar collapse
  adb logcat -c
  echo "=== CASE $method ===" | tee -a "$RUNNER_TEMP/NOTIFICATION-ANDROID-RESULTS.txt"
  adb shell am instrument -w -r -e class "$class#$method" app.falseheat.clips.x86audit.test/androidx.test.runner.AndroidJUnitRunner | tee -a "$RUNNER_TEMP/NOTIFICATION-ANDROID-RESULTS.txt" || true
  echo "=== CASE $method ===" >> "$RUNNER_TEMP/NOTIFICATION-DIAGNOSTIC.txt"
  adb logcat -d -s KlipsNotificationTest:E >> "$RUNNER_TEMP/NOTIFICATION-DIAGNOSTIC.txt" || true
  adb exec-out run-as app.falseheat.clips.x86audit cat files/notification-debug.png > "$RUNNER_TEMP/notification-$method.png" 2>/dev/null || true
  python3 - "$RUNNER_TEMP/notification-$method.png" "$RUNNER_TEMP/notification-debug.png" <<'PY'
import pathlib,sys
p=pathlib.Path(sys.argv[1])
if p.is_file() and p.stat().st_size>=100 and p.read_bytes()[:8]==b'\x89PNG\r\n\x1a\n':
    pathlib.Path(sys.argv[2]).write_bytes(p.read_bytes())
PY
done
notification=0
python3 scripts/verify-notification-instrumentation.py "$RUNNER_TEMP/NOTIFICATION-ANDROID-RESULTS.txt" "$RUNNER_TEMP/NOTIFICATION-ANDROID-RESULTS.json" || notification=$?
echo "BASE_ANDROID_EXIT=$base NOTIFICATION_TEST_EXIT=$notification"
test "$base" = 0 && test "$notification" = 0

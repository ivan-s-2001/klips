#!/usr/bin/env bash
set -euo pipefail
diagnostics() {
  result=$?
  if (( result != 0 )); then
    adb shell getprop sys.boot_completed || true
    adb shell service check activity || true
    adb shell service check package || true
    adb logcat -d -b crash -b system -t 180 || true
  fi
  exit "$result"
}
trap diagnostics EXIT
ready() {
  [[ "$(adb shell getprop sys.boot_completed | tr -d '\r\n')" == 1 ]] &&
  adb shell service check activity | grep -q ': found' &&
  adb shell service check package | grep -q ': found' &&
  adb shell cmd user is-user-unlocked 0 | grep -q true &&
  adb shell cmd activity get-config | grep -q 'config:' &&
  adb shell cmd package list packages android | grep -q '^package:android'
}
# boot_completed may remain set while system_server restarts. Require a sustained
# healthy binder/launcher/user state, not just a live kernel or connected adb.
consecutive=0
for attempt in $(seq 1 36); do
  if ready; then ((consecutive+=1)); else consecutive=0; fi
  ((consecutive>=4)) && break
  sleep 5
done
((consecutive>=4))
page="$(adb shell getconf PAGE_SIZE | tr -d '\r\n')"
printf 'Actual emulator kernel PAGE_SIZE=%s\n' "$page"
[[ "$page" == "16384" ]]
printf '16KB linker compatibility option: '; adb shell getprop bionic.linker.16kb.app_compat.enabled
adb install -r -t receiver-test/build/outputs/apk/debug/receiver-test-debug.apk
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
ready
# Explicit classes exclude the separately verified production-package upgrade tests.
adb shell am instrument -w -r -e class 'app.falseheat.clips.EngineRuntimeTest,app.falseheat.clips.GalleryTest,app.falseheat.clips.LibraryUiTest' app.falseheat.clips.debug.test/androidx.test.runner.AndroidJUnitRunner | tee "$RUNNER_TEMP/klips-16k-instrumentation.txt"
python3 scripts/check-16k-instrumentation.py "$RUNNER_TEMP/klips-16k-instrumentation.txt"
ready
screens="$RUNNER_TEMP/klips-screenshots"
mkdir -p "$screens"
for name in gallery.png add-link.png share-target.png; do
  adb exec-out run-as app.falseheat.clips.debug cat "files/$name" > "$screens/$name"
done
python3 scripts/check-png.py "$screens"/{gallery,add-link,share-target}.png

#!/usr/bin/env bash
# Runs only instrumented synthetic test content on the disposable CI emulator.
set -uo pipefail
adb install -r -t receiver-test/build/outputs/apk/debug/receiver-test-debug.apk || exit 1
./gradlew --no-configuration-cache :app:connectedDebugAndroidTest
result=$?
screens="$RUNNER_TEMP/klips-screenshots"
mkdir -p "$screens"
capture() {
  for name in gallery.png add-link.png share-target.png; do
    tmp="$screens/.$name"
    # adb exec-out may exit successfully while emitting shell error text; validate real PNG bytes.
    if adb exec-out run-as app.falseheat.clips.debug cat "files/$name" > "$tmp" &&
       python3 scripts/check-png.py "$tmp"; then
      mv "$tmp" "$screens/$name"
    else
      rm -f "$tmp" "$screens/$name"
    fi
  done
}
valid_count() { find "$screens" -maxdepth 1 -name '*.png' ! -name '.*' | wc -l; }
capture
if [[ "$(valid_count)" -lt 3 ]]; then
  # UTP can uninstall test/target packages at the end of connected tests. Reinstall
  # the same CI APKs, run only the synthetic screenshot cases manually, then pull
  # from the now-retained debuggable target before teardown.
  adb install -r -t app/build/outputs/apk/debug/app-debug.apk &&
  adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk &&
  adb shell am instrument -w -r -e class 'app.falseheat.clips.LibraryUiTest,app.falseheat.clips.GalleryTest#androidShareTargetLaunchesWithTextOnly' app.falseheat.clips.debug.test/androidx.test.runner.AndroidJUnitRunner | tee "$RUNNER_TEMP/klips-manual-ui-tests.txt"
  capture
fi
# Never send duplicate or invalid PNG assets. No false screenshots.
shopt -s nullglob
images=("$screens"/*.png)
if (( ${#images[@]} > 0 )); then
  if ! python3 scripts/check-png.py "${images[@]}"; then rm -f "${images[@]}"; fi
fi
if (( result == 0 )); then python3 scripts/print-android-results.py --require || exit 1; fi
exit "$result"

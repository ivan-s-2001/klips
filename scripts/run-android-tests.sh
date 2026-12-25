#!/usr/bin/env bash
# Runs only instrumented synthetic test content on the disposable CI emulator.
set -uo pipefail
./gradlew --no-configuration-cache :app:connectedDebugAndroidTest
result=$?
mkdir -p "$RUNNER_TEMP/klips-screenshots"
for name in gallery.png add-link.png share-target.png; do
  adb exec-out run-as app.falseheat.clips.debug cat "files/$name" > "$RUNNER_TEMP/klips-screenshots/$name" || rm -f "$RUNNER_TEMP/klips-screenshots/$name"
done
exit "$result"

#!/usr/bin/env bash
set -euo pipefail
dir="$RUNNER_TEMP/klips-upgrade"
runner="app.falseheat.clips.test/androidx.test.runner.AndroidJUnitRunner"
adb install -r -t "$dir/old.apk"
adb install -r -t "$dir/test.apk"
adb shell am instrument -w -r -e class 'app.falseheat.clips.PersistenceSeedTest#seedVersion100' "$runner" | tee "$dir/seed.log"
grep -F 'OK (1 test)' "$dir/seed.log"
# Android package manager must accept the higher version with same signing identity.
# No adb uninstall or clearing app data between these two calls.
adb install -r -t "$dir/new.apk"
adb shell am instrument -w -r -e class 'app.falseheat.clips.PersistenceVerifyTest#verifyVersion101' "$runner" | tee "$dir/verify.log"
grep -F 'OK (1 test)' "$dir/verify.log"

#!/usr/bin/env bash
set -euo pipefail
page="$(adb shell getconf PAGE_SIZE | tr -d '\r\n')"
printf 'Actual emulator kernel PAGE_SIZE=%s\n' "$page"
[[ "$page" == "16384" ]]
printf '16KB linker compatibility option: '; adb shell getprop bionic.linker.16kb.app_compat.enabled
# Run complete debug instrumentation suite with the same patched APK; no external media.
bash scripts/run-android-tests.sh

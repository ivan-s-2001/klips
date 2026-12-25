#!/usr/bin/env bash
# Full 0.1.6 feature integration on the disposable x86 Android 15 emulator.
set -uo pipefail
export LC_ALL=C
test "$(adb get-serialno | tr -d '\r')" = emulator-5554 || exit 1
test "$(adb shell getprop ro.product.cpu.abi | tr -d '\r')" = x86_64 || exit 1
dir="$RUNNER_TEMP/klips-016-feature-results"
mkdir -p "$dir"
failed=0
restore() {
  adb shell wm user-rotation lock 0 >/dev/null 2>&1 || true
  adb shell wm size reset >/dev/null 2>&1 || true
  adb shell wm density reset >/dev/null 2>&1 || true
  adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true
}
trap restore EXIT
fresh() {
  adb shell am force-stop app.falseheat.clips.receiver || return 1
  adb install -r -t receiver-test/build/outputs/apk/debug/receiver-test-debug.apk || return 1
  for pkg in app.falseheat.clips.x86audit.test app.falseheat.clips.x86audit; do
    if adb shell pm path "$pkg" | tr -d '\r' | grep -Fq 'base.apk'; then adb uninstall "$pkg" | grep -Fx Success || return 1; fi
    if adb shell pm path "$pkg" | tr -d '\r' | grep -Fq 'base.apk'; then return 1; fi
  done
  adb install -r -t app/build/outputs/apk/debug/app-debug.apk || return 1
  adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || return 1
  adb shell pm list instrumentation | grep -F 'app.falseheat.clips.x86audit.test/androidx.test.runner.AndroidJUnitRunner' || return 1
  adb shell pm grant app.falseheat.clips.x86audit android.permission.POST_NOTIFICATIONS || return 1
  adb shell cmd statusbar collapse || true
}
verify_case() {
  python3 - "$1" "$2" <<'PY'
import sys,pathlib,re
f,method=sys.argv[1:]
t=pathlib.Path(f).read_text(errors='replace')
assert re.search(r'^INSTRUMENTATION_STATUS: test='+re.escape(method)+r'$',t,re.M),t[-2000:]
assert len(re.findall(r'^INSTRUMENTATION_STATUS_CODE: 0$',t,re.M))==1 and not re.search(r'^INSTRUMENTATION_STATUS_CODE: -\d+',t,re.M),t[-2000:]
assert re.search(r'^INSTRUMENTATION_CODE: -1$',t,re.M) and 'OK (1 test)' in t,t[-2000:]
PY
}
run_case() {
  local mode="$1" klass="$2" method="$3" label="$4"; shift 4
  if ! fresh; then echo "Fresh install failed: $label"; failed=1; return; fi
  adb shell am instrument -w -r -e designMode "$mode" -e class "app.falseheat.clips.$klass#$method" app.falseheat.clips.x86audit.test/androidx.test.runner.AndroidJUnitRunner | tee "$dir/$label.txt" || failed=1
  if verify_case "$dir/$label.txt" "$method"; then echo "ACTUAL FEATURE PASS $label"; else failed=1; fi
  for extra in auto-rotation-failure.png auto-cancel-failure.png "reels-$mode-playback-failure.png"; do
    if adb shell run-as app.falseheat.clips.x86audit test -f "files/$extra"; then
      adb exec-out run-as app.falseheat.clips.x86audit cat "files/$extra" > "$dir/$extra" 2>/dev/null || true
    fi
  done
  for name in "$@"; do
    adb exec-out run-as app.falseheat.clips.x86audit cat "files/$name" > "$dir/$name" 2>/dev/null || true
    if ! python3 - "$dir/$name" <<'PY'
import pathlib,sys
p=pathlib.Path(sys.argv[1]);assert p.is_file() and p.stat().st_size>10000 and p.read_bytes()[:8]==b'\x89PNG\r\n\x1a\n'
PY
    then rm -f "$dir/$name"; failed=1; fi
  done
}
restore
# Fresh emulator may still show setup/launcher. Verify there is no stale
# system chooser from another case before starting the independent source.
adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null
adb shell cmd statusbar collapse || true
sleep 1
if adb shell dumpsys activity activities | grep 'topResumedActivity' | grep -Eq 'ChooserActivity|intentresolver'; then echo 'Unexpected stale chooser'; exit 1;fi
run_case default AutoShareTest visibleCancelDoesNotPublishMediaOrChooser auto-cancel auto-cancel-before.png auto-cancel-after.png
adb exec-out run-as app.falseheat.clips.x86audit cat files/actual-cancel-tap.txt > "$dir/actual-cancel-tap.txt" 2>/dev/null || true
if [[ ! -s "$dir/actual-cancel-tap.txt" ]]; then echo "Missing actual measured tap evidence"; failed=1;fi
echo "FOCUSED_CANCEL_EXIT=$failed"
exit "$failed"

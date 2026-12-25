#!/usr/bin/env bash
# Full 0.1.8 feature integration on the disposable x86 Android 15 emulator.
set -uo pipefail
export LC_ALL=C
test "$(adb get-serialno | tr -d '\r')" = emulator-5554 || exit 1
test "$(adb shell getprop ro.product.cpu.abi | tr -d '\r')" = x86_64 || exit 1
dir="$RUNNER_TEMP/klips-018-player-focus-results"
mkdir -p "$dir"
# The previous disposable emulator had a system Messages ANR dialog.
# Disable only known preinstalled unrelated messaging packages, never Klips
# or global ANR dialogs. Log exact package evidence and fail if not identified.
found=0
for pkg in com.google.android.apps.messaging com.android.messaging; do
  if adb shell pm list packages -s "$pkg" | tr -d '\r' | grep -Fxq "package:$pkg";then
    adb shell pm path "$pkg" | tee -a "$dir/system-messages-preflight.txt" | grep -F 'package:' || exit 1
    adb shell am force-stop "$pkg" || exit 1
    adb shell pm disable-user --user 0 "$pkg" | tee -a "$dir/system-messages-preflight.txt" | grep -F 'disabled-user' || exit 1
    adb shell pm list packages -d "$pkg" | tr -d '\r' | grep -Fx "package:$pkg" || exit 1
    found=$((found+1))
  fi
done
if [[ "$found" -lt 1 ]]; then
  adb shell pm list packages -s | grep -Ei 'messag|sms' | tee -a "$dir/system-messages-preflight.txt" || true
  echo 'Known unrelated preinstalled Messages package not identified' | tee -a "$dir/system-messages-preflight.txt"
  exit 1
fi
echo "Disposable Messages preflight verified: $found packages; Klips app and global error dialogs untouched" | tee -a "$dir/system-messages-preflight.txt"
failed=0
restore() {
  adb shell wm user-rotation lock 0 >/dev/null 2>&1 || true
  adb shell wm size reset >/dev/null 2>&1 || true
  adb shell wm density reset >/dev/null 2>&1 || true
  adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true
}
server=""
cleanup(){ restore; [[ -z "$server" ]] || kill "$server" 2>/dev/null || true; }
trap cleanup EXIT
python3 scripts/cobalt-synthetic-tls-fixture.py --cert "$RUNNER_TEMP/cobalt-test.pem" --key "$RUNNER_TEMP/cobalt-test.key" --media app/src/androidTest/assets/test-tone.mp4 > "$dir/cobalt-server.txt" 2>&1 &
server=$!
for i in {1..20}; do curl --noproxy '*' --fail --silent --cacert "$RUNNER_TEMP/cobalt-test.pem" --connect-to 10.0.2.2:19276:127.0.0.1:19276 https://10.0.2.2:19276/health | grep -Fx ok && break; sleep 1; done
kill -0 "$server" || exit 1
adb install -r -t receiver-test/build/outputs/apk/debug/receiver-test-debug.apk || exit 1
fresh() {
  local grant="$1"
  adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null || return 1
  adb shell cmd statusbar collapse || true
  if adb shell dumpsys activity activities | grep 'topResumedActivity' | grep -Eq 'ChooserActivity|intentresolver'; then
    adb shell input keyevent KEYCODE_BACK || return 1
    adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null || return 1
  fi
  if adb shell dumpsys activity activities | grep 'topResumedActivity' | grep -Eq 'ChooserActivity|intentresolver'; then return 1;fi
  adb shell am force-stop app.falseheat.clips.receiver || return 1
  for pkg in app.falseheat.clips.x86audit.test app.falseheat.clips.x86audit; do
    if adb shell pm path "$pkg" | tr -d '\r' | grep -Fq 'base.apk'; then adb uninstall "$pkg" | grep -Fx Success || return 1; fi
    if adb shell pm path "$pkg" | tr -d '\r' | grep -Fq 'base.apk'; then return 1; fi
  done
  adb install -r -t app/build/outputs/apk/debug/app-debug.apk || return 1
  adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || return 1
  adb shell pm list instrumentation | grep -F 'app.falseheat.clips.x86audit.test/androidx.test.runner.AndroidJUnitRunner' || return 1
  if [[ "$grant" == yes ]];then adb shell pm grant app.falseheat.clips.x86audit android.permission.POST_NOTIFICATIONS || return 1;fi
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
  local grant=no
  [[ "$label" == auto-* || "$label" == notification-* || "$label" == queue-local-route || "$label" == local-engine-* ]] && grant=yes
  if ! fresh "$grant"; then echo "Fresh install failed: $label"; failed=1; return; fi
  adb shell am instrument -w -r -e designMode "$mode" -e class "app.falseheat.clips.$klass#$method" app.falseheat.clips.x86audit.test/androidx.test.runner.AndroidJUnitRunner | tee "$dir/$label.txt" || failed=1
  adb logcat -d -s KlipsControls:I KlipsPlayer:W MediaPlayer:W VideoView:W | tail -100 > "$dir/$label-gesture.txt" || failed=1
  cat "$dir/$label-gesture.txt"
  if verify_case "$dir/$label.txt" "$method"; then echo "ACTUAL FEATURE PASS $label"; else failed=1; fi
  for extra in "reels-controls-$mode-find-failure.png" "reels-controls-$mode-failure.png"; do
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
adb shell wm size 720x1280 || failed=1
adb shell wm density 360 || failed=1
adb shell settings put system font_scale 1.5 || failed=1
sleep 3
run_case small PlayerControlsTest physicalHoldSpeedMuteSeekAndRotationPreserveOneDecoder reels-controls-small reels-controls-small.png reels-controls-small-boost.png reels-controls-small-paused-seek.png
restore
adb shell wm user-rotation lock 1 || failed=1
sleep 3
run_case landscape PlayerControlsTest physicalHoldSpeedMuteSeekAndRotationPreserveOneDecoder reels-controls-landscape reels-controls-landscape.png reels-controls-landscape-boost.png reels-controls-landscape-paused-seek.png
restore
if ! python3 - "$dir" <<'PY'
import pathlib,hashlib,sys,struct
p=pathlib.Path(sys.argv[1])
for mode,expected in [('small',(720,1280)),('landscape',(1920,1080))]:
 names=[f'reels-controls-{mode}.png',f'reels-controls-{mode}-boost.png',f'reels-controls-{mode}-paused-seek.png']
 raw=[(p/n).read_bytes() for n in names]
 assert all(b[:8]==b'\x89PNG\r\n\x1a\n' and len(b)>10000 and struct.unpack('>II',b[16:24])==expected for b in raw),mode
 assert len({hashlib.sha256(b).hexdigest() for b in raw})==3,mode
PY
then failed=1;fi
if [[ "$failed" == 0 ]];then printf '{"actualAndroidInstrumentation":true,"passed":2,"expected":2,"failed":0}\n' > "$dir/PLAYER-FOCUS-018-RESULTS.json";fi
exit "$failed"

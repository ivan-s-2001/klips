#!/usr/bin/env bash
set -uo pipefail
export LC_ALL=C
test "$(adb get-serialno | tr -d '\r')" = emulator-5554 || exit 1
test "$(adb shell getprop ro.product.cpu.abi | tr -d '\r')" = x86_64 || exit 1
dir="$RUNNER_TEMP/klips-017-feature-results"; mkdir -p "$dir"
failed=0
restore(){ adb shell wm size reset >/dev/null 2>&1 || true; adb shell wm density reset >/dev/null 2>&1 || true; adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true; }
trap restore EXIT
fresh(){
 adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null || return 1
 for pkg in app.falseheat.clips.x86audit.test app.falseheat.clips.x86audit;do
   if adb shell pm path "$pkg" | tr -d '\r' | grep -Fq base.apk;then adb uninstall "$pkg"|grep -Fx Success||return 1;fi
   if adb shell pm path "$pkg" | tr -d '\r' | grep -Fq base.apk;then return 1;fi
 done
 adb install -r -t app/build/outputs/apk/debug/app-debug.apk||return 1
 adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk||return 1
 adb shell pm list instrumentation | grep -F 'app.falseheat.clips.x86audit.test/androidx.test.runner.AndroidJUnitRunner'||return 1
 adb shell cmd statusbar collapse||true
}
run(){
 local mode="$1" klass="$2" method="$3" label="$4" png="$5"
 if ! fresh;then failed=1;return;fi
 adb shell am instrument -w -r -e designMode "$mode" -e class "app.falseheat.clips.$klass#$method" app.falseheat.clips.x86audit.test/androidx.test.runner.AndroidJUnitRunner | tee "$dir/$label.txt"||failed=1
 if ! python3 - "$dir/$label.txt" "$method" <<'PY'
import pathlib,sys,re
s=pathlib.Path(sys.argv[1]).read_text(errors='replace');m=sys.argv[2]
assert re.search(r'^INSTRUMENTATION_STATUS: test='+re.escape(m)+r'$',s,re.M),s[-3000:]
assert len(re.findall(r'^INSTRUMENTATION_STATUS_CODE: 0$',s,re.M))==1 and not re.search(r'^INSTRUMENTATION_STATUS_CODE: -\d+',s,re.M),s[-3000:]
assert re.search(r'^INSTRUMENTATION_CODE: -1$',s,re.M) and 'OK (1 test)' in s,s[-3000:]
PY
 then failed=1;else echo "ACTUAL FOCUSED UI PASS $label";fi
 adb exec-out run-as app.falseheat.clips.x86audit cat "files/$png" > "$dir/$png" 2>/dev/null||true
 if ! python3 - "$dir/$png" "$mode" <<'PY'
import pathlib,sys,struct
p=pathlib.Path(sys.argv[1]);b=p.read_bytes()
assert len(b)>10000 and b[:8]==b'\x89PNG\r\n\x1a\n',p
assert struct.unpack('>II',b[16:24])==((720,1280) if sys.argv[2]=='small' else (1080,1920)),p
PY
 then rm -f "$dir/$png";failed=1;fi
}
restore
run default WelcomeUiTest welcomeUsesActualPlatformsAndConsentOnceWithHelpReplay welcome-default welcome-default.png
run default CobaltSettingsUiTest noPublicDefaultAndExplicitOwnerEndpointChoice cobalt-settings-default cobalt-settings-default.png
adb shell wm size 720x1280||failed=1
adb shell wm density 360||failed=1
adb shell settings put system font_scale 1.5||failed=1
sleep 3
run small WelcomeUiTest welcomeUsesActualPlatformsAndConsentOnceWithHelpReplay welcome-small welcome-small.png
run small CobaltSettingsUiTest noPublicDefaultAndExplicitOwnerEndpointChoice cobalt-settings-small cobalt-settings-small.png
restore
if [[ "$failed" = 0 ]];then
 python3 - "$dir" <<'PY'
import pathlib,sys,hashlib,json
p=pathlib.Path(sys.argv[1]);png=list(p.glob('*.png'))
assert len(png)==4 and len({hashlib.sha256(f.read_bytes()).hexdigest() for f in png})==4
(p/"FEATURE-017-UI-RESULTS.json").write_text(json.dumps({"actualAndroidInstrumentation":True,"expected":4,"passed":4,"failed":0,"cases":["welcome-default","welcome-small","cobalt-settings-default","cobalt-settings-small"],"priorIndependentRun":51848510110},indent=2)+"\n")
PY
fi
echo "FOCUSED_UI_EXIT=$failed"
exit "$failed"

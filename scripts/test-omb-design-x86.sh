#!/usr/bin/env bash
# Real screenshots and test outcomes from isolated CI emulator only.
set -euo pipefail
export LC_ALL=C
test "$(adb get-serialno | tr -d '\r')" = emulator-5554
test "$(adb shell getprop ro.product.cpu.abi | tr -d '\r')" = x86_64
# AGP can uninstall app/test on a failed suite. Install exact same built
# pair independently for responsive UI testing, and verify instrumentation exists.
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell pm list instrumentation | grep -F 'app.falseheat.clips.x86audit.test/androidx.test.runner.AndroidJUnitRunner'
mkdir -p "$RUNNER_TEMP/omb-design-screens"
restore() {
  adb shell wm size reset || true
  adb shell wm density reset || true
  adb shell settings put system font_scale 1.0 || true
}
trap restore EXIT
failed=0
for mode in default small; do
  if [[ "$mode" == small ]]; then
    adb shell am force-stop app.falseheat.clips.x86audit
    adb shell wm size 720x1280
    adb shell wm density 360
    adb shell settings put system font_scale 1.5
    sleep 3
  fi
  adb shell wm size
  adb shell wm density
  adb shell settings get system font_scale
  adb shell am instrument -w -r -e designMode "$mode" -e class app.falseheat.clips.DesignUiTest app.falseheat.clips.x86audit.test/androidx.test.runner.AndroidJUnitRunner | tee "$RUNNER_TEMP/omb-design-$mode.txt" || failed=1
  if ! python3 - "$RUNNER_TEMP/omb-design-$mode.txt" <<'PY'
import pathlib,sys,re
s=pathlib.Path(sys.argv[1]).read_text(errors='replace')
assert re.search(r'^INSTRUMENTATION_STATUS: test=galleryAndFormsInBothThemesAtActualViewport$',s,re.M),s[-3000:]
assert re.search(r'^INSTRUMENTATION_STATUS_CODE: 0$',s,re.M) and not re.search(r'^INSTRUMENTATION_STATUS_CODE: -\d+',s,re.M),s[-3000:]
assert re.search(r'^INSTRUMENTATION_CODE: -1$',s,re.M) and 'OK (1 test)' in s,s[-3000:]
PY
  then failed=1; fi
  for name in "omb-gallery-$mode-light.png" "omb-gallery-$mode-dark.png" "omb-sort-$mode.png" "omb-add-$mode.png" "omb-settings-$mode.png"; do
    target="$RUNNER_TEMP/omb-design-screens/$name"
    adb exec-out run-as app.falseheat.clips.x86audit cat "files/$name" > "$target" 2>/dev/null || true
    if ! python3 - "$target" <<'PY'
import pathlib,sys
p=pathlib.Path(sys.argv[1])
assert p.is_file() and p.stat().st_size>10000 and p.read_bytes()[:8]==b'\x89PNG\r\n\x1a\n'
PY
    then rm -f "$target"; failed=1; fi
  done
done
if ! python3 - "$RUNNER_TEMP/omb-design-screens" <<'PY'
import pathlib,sys,hashlib,struct
files=sorted(pathlib.Path(sys.argv[1]).glob('*.png'))
assert len(files)==10,files
seen=set()
for p in files:
 b=p.read_bytes()
 assert len(b)>10000 and b[:8]==b'\x89PNG\r\n\x1a\n',p
 w,h=struct.unpack('>II',b[16:24])
 expected=(720,1280) if 'small' in p.name else (1080,1920)
 assert (w,h)==expected,(p,w,h)
 digest=hashlib.sha256(b).hexdigest()
 assert digest not in seen,p
 seen.add(digest)
 print('REAL DESIGN SCREEN',p.name,w,h,len(b),digest)
PY
then failed=1; fi
exit "$failed"

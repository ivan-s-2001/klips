#!/usr/bin/env bash
# Full 0.1.8 feature integration on the disposable x86 Android 15 emulator.
set -uo pipefail
export LC_ALL=C
test "$(adb get-serialno | tr -d '\r')" = emulator-5554 || exit 1
test "$(adb shell getprop ro.product.cpu.abi | tr -d '\r')" = x86_64 || exit 1
dir="$RUNNER_TEMP/klips-018-combined-results"
mkdir -p "$dir"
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
  if verify_case "$dir/$label.txt" "$method"; then echo "ACTUAL FEATURE PASS $label"; else failed=1; fi
  for extra in auto-rotation-failure.png auto-cancel-failure.png; do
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
run_case default EngineRuntimeTest pinnedRuntimeDownloadsSyntheticOwnVideoWithAudio native-progressive
run_case default EngineRuntimeTest pinnedRuntimeMergesSeparateSyntheticVideoAndAudio native-split
run_case default EngineRuntimeTest sourceBuiltNativeDependenciesRunInsideAndroid native-dependencies
run_case default EngineRuntimeTest cancelsActiveSyntheticDownload native-cancel
run_case default LocalMediaExecutorTest ownProgressiveAndActualNativeSeparateMuxContainBothTracks local-engine-mux
run_case default LocalMediaExecutorTest accessRefusedAndCanceledLocalTransferNeverPublishOrLeavePartialFile local-engine-denied
run_case default LocalMediaExecutorTest actualOwnTlsBytesRedirectSizeAndCancellation local-engine-tls
run_case default QueueLocalRouteTest configuredLegacyEndpointCannotRouteNewOrRetriedWork queue-local-route
run_case default CobaltStoreTest endpointSnapshotIsExplicitDurableAndDuplicateKeepsActiveRoute legacy-store
run_case default AutoShareTest foregroundAutomaticallySharesExactlyOnceAndReturnsToSource auto-foreground auto-share-progress.png
run_case default AutoShareTest leavingVisibleFlowNeverOpensChooserFromBackground auto-background
run_case default AutoShareTest activityRecreationKeepsSameQueuedClipAndOneChooser auto-recreation
run_case default AutoShareTest visibleCancelDoesNotPublishMediaOrChooser auto-cancel
run_case default NotificationShareTest quickShareCompletionThenCancelSequence notification-sequence
run_case default NotificationShareTest quickShareReturnsProgressDeduplicatesAndUserTapOpensChooser notification-share
run_case default NotificationShareTest quickShareCancelNotificationStopsActiveQueue notification-cancel
run_case default LocalEngineSettingsUiTest localEngineHasNoServerControlAndPlatformShelfRemains local-settings-default local-settings-default.png
run_case default PlayerNavigationTest physicalVerticalSwipeUsesFilteredOrderAndRecreationKeepsClip reels-default reels-default.png
run_case default PlayerControlsTest physicalHoldSpeedMuteSeekAndRotationPreserveOneDecoder reels-controls-default reels-controls-default.png reels-controls-default-boost.png reels-controls-default-paused-seek.png reels-controls-rotated.png
adb shell wm size 720x1280 || failed=1
adb shell wm density 360 || failed=1
adb shell settings put system font_scale 1.5 || failed=1
sleep 3
run_case small LocalEngineSettingsUiTest localEngineHasNoServerControlAndPlatformShelfRemains local-settings-small local-settings-small.png
run_case small PlayerNavigationTest physicalVerticalSwipeUsesFilteredOrderAndRecreationKeepsClip reels-small reels-small.png
run_case small PlayerControlsTest physicalHoldSpeedMuteSeekAndRotationPreserveOneDecoder reels-controls-small reels-controls-small.png reels-controls-small-boost.png reels-controls-small-paused-seek.png
restore
adb shell wm user-rotation lock 1 || failed=1
sleep 3
run_case landscape PlayerNavigationTest physicalVerticalSwipeUsesFilteredOrderAndRecreationKeepsClip reels-landscape reels-landscape.png
run_case landscape PlayerControlsTest physicalHoldSpeedMuteSeekAndRotationPreserveOneDecoder reels-controls-landscape reels-controls-landscape.png reels-controls-landscape-boost.png reels-controls-landscape-paused-seek.png
restore
if ! python3 - "$dir" <<'PY'
import pathlib,hashlib,sys,struct
p=pathlib.Path(sys.argv[1])
for mode,expected in [('default',(1080,1920)),('small',(720,1280)),('landscape',(1920,1080))]:
 names=[f'reels-controls-{mode}.png',f'reels-controls-{mode}-boost.png',f'reels-controls-{mode}-paused-seek.png']
 raw=[(p/n).read_bytes() for n in names]
 assert all(b[:8]==b'\x89PNG\r\n\x1a\n' and len(b)>10000 and struct.unpack('>II',b[16:24])==expected for b in raw),mode
 assert len({hashlib.sha256(b).hexdigest() for b in raw})==3,mode
PY
then failed=1;fi
# Last, actual application update on same signed x86 test package. Fresh
# removal occurs BEFORE old version seed, never between old and new.
restore
for pkg in app.falseheat.clips.x86audit.test app.falseheat.clips.x86audit; do
  if adb shell pm path "$pkg" | tr -d '\r' | grep -Fq 'base.apk'; then adb uninstall "$pkg" | grep -Fx Success || failed=1; fi
done
verify_installed_cert() {
  local pkg="$1" label="$2"
  local installed actual
  installed="$(adb shell pm path "$pkg" | tr -d '\r' | sed -n 's/^package://p' | head -1)"
  [[ "$installed" == */base.apk ]] || return 1
  actual="$dir/upgrade-installed-$label.apk"
  adb pull "$installed" "$actual" >/dev/null || return 1
  local bt
  bt="$(find "$ANDROID_HOME/build-tools" -type f -name apksigner | sort -V | tail -1)"
  "$bt" verify --verbose --print-certs "$actual" > "$dir/upgrade-installed-$label-cert.txt" || return 1
  rm -f "$actual"
  python3 - "$dir/upgrade-installed-$label-cert.txt" "$RUNNER_TEMP/upgrade-$label-digest.txt" <<'PY'
import pathlib,re,sys
report=pathlib.Path(sys.argv[1]).read_text()
assert re.search(r'^Number of signers: 1$',report,re.M),report
values=set(re.findall(r'^(?:V[123](?:\.\d+)? Signer:|Signer #1) certificate SHA-256 digest: ([0-9a-f]{64})$',report,re.M))
assert len(values)==1 and next(iter(values))==pathlib.Path(sys.argv[2]).read_text().strip(),values
PY
}
if adb install -r -t "$RUNNER_TEMP/klips-017-old.apk" &&
   adb install -r -t "$RUNNER_TEMP/klips-018-upgrade-test.apk" &&
   verify_installed_cert app.falseheat.clips.x86audit old &&
   verify_installed_cert app.falseheat.clips.x86audit.test test; then
  adb shell am instrument -w -r -e class 'app.falseheat.clips.UpgradeFrom017SeedTest#seedVersion8VideoAlbumAndPreferences' app.falseheat.clips.x86audit.test/androidx.test.runner.AndroidJUnitRunner | tee "$dir/upgrade-seed.txt" || failed=1
  if verify_case "$dir/upgrade-seed.txt" seedVersion8VideoAlbumAndPreferences; then
    # No uninstall/clear or signer changes here.
    if adb install -r -t "$RUNNER_TEMP/klips-018-upgrade-new.apk" && verify_installed_cert app.falseheat.clips.x86audit new; then
      adb shell am instrument -w -r -e class 'app.falseheat.clips.UpgradeFrom017VerifyTest#verifyVersion9RetainsMediaAlbumAndDoesNotForceWelcome' app.falseheat.clips.x86audit.test/androidx.test.runner.AndroidJUnitRunner | tee "$dir/upgrade-verify.txt" || failed=1
      if verify_case "$dir/upgrade-verify.txt" verifyVersion9RetainsMediaAlbumAndDoesNotForceWelcome;then echo 'ACTUAL CODE8 TO CODE9 UPGRADE PASS';else failed=1;fi
    else failed=1;fi
  else failed=1;fi
else failed=1;fi
if [[ "$failed" == 0 ]];then
 python3 - "$dir" <<'PY'
import json,pathlib,sys
p=pathlib.Path(sys.argv[1])
labels=["native-progressive","native-split","native-dependencies","native-cancel","local-engine-mux","local-engine-denied","local-engine-tls","queue-local-route","legacy-store","auto-foreground","auto-background","auto-recreation","auto-cancel","notification-sequence","notification-share","notification-cancel","local-settings-default","reels-default","reels-controls-default","local-settings-small","reels-small","reels-controls-small","reels-landscape","reels-controls-landscape","upgrade-seed","upgrade-verify"]
assert all((p/(name+".txt")).is_file() for name in labels)
(p/"COMBINED-018-CHANGED-RESULTS.json").write_text(json.dumps({"actualAndroidInstrumentation":True,"expected":26,"passed":26,"failed":0,"cases":labels,"upgradeFrom":8,"upgradeTo":9,"localOnly":True},indent=2)+"\n")
PY
fi
echo "COMBINED_CHANGED_EXIT=$failed"
exit "$failed"

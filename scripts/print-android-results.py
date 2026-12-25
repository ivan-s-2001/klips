#!/usr/bin/env python3
"""Print testcase-level details; optionally fail closed on missing/failed Android tests."""
from pathlib import Path
from xml.etree import ElementTree as ET
import sys
reports = Path("app/build/outputs/androidTest-results/connected")
cases = {}
for path in reports.rglob("TEST-*.xml"):
    root = ET.parse(path).getroot()
    for case in root.iter("testcase"):
        fail = case.find("failure")
        err = case.find("error")
        skip = case.find("skipped")
        problem = fail if fail is not None else err
        status = "FAIL" if problem is not None else "SKIP" if skip is not None else "PASS"
        key = (case.get("classname"), case.get("name"))
        if key in cases and cases[key] != status:
            cases[key] = "FAIL"
        else:
            cases[key] = status
        print(f"{status} {key[0]}#{key[1]}")
        if problem is not None:
            print((problem.get("message", "") + "\n" + (problem.text or ""))[:10000])
if "--require" in sys.argv:
    prefix = "app.falseheat.clips."
    expected = {
        prefix+"EngineRuntimeTest": {"pinnedRuntimeDownloadsSyntheticOwnVideoWithAudio","pinnedRuntimeMergesSeparateSyntheticVideoAndAudio","sourceBuiltNativeDependenciesRunInsideAndroid","cancelsActiveSyntheticDownload"},
        prefix+"GalleryTest": {"uniqueNamesPendingCancelAndGalleryIndex","androidShareTargetLaunchesWithTextOnly","shareBackReturnsToIndependentSourceApp","independentReceiverReadsBothRealMediaTracksUsingGrantedUri","onlyExplicitSourceSilenceAllowsVideoWithoutAudio","queueStateAndLateCancelAreAtomic"},
        prefix+"LibraryUiTest": {"galleryOpensAddSheetAndSettingsWithoutLeavingApp","galleryShowsActualFixtureWithSearchAndProtectedDelete","deniedNotificationShowsUnsentBackgroundClipUntilUserOpensChooser","galleryVisualFixtureDisplaysRealFramesAtSeveralAspectRatios","settingsShowsOpenSourceLicenseText"},
    }
    missing = [(c,n) for c,ns in expected.items() for n in ns if cases.get((c,n)) != "PASS"]
    if missing or "FAIL" in cases.values():
        raise SystemExit(f"Android test gate failed: missing/nonpassing={missing}; results={len(cases)}")
    print("Android test gate: 15/15 expected cases PASS")

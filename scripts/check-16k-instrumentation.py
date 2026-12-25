#!/usr/bin/env python3
"""Reject empty, partial or failed adb instrumentation results even when adb exits zero."""
import pathlib
import re
import sys
import xml.etree.ElementTree as ET
source=pathlib.Path(sys.argv[1])
raw=source.read_text(errors="replace").replace("\r", "")
prefix="app.falseheat.clips."
expected={
    prefix+"EngineRuntimeTest": {"pinnedRuntimeDownloadsSyntheticOwnVideoWithAudio","pinnedRuntimeMergesSeparateSyntheticVideoAndAudio"},
    prefix+"GalleryTest": {"uniqueNamesPendingCancelAndGalleryIndex","androidShareTargetLaunchesWithTextOnly","independentReceiverReadsBothRealMediaTracksUsingGrantedUri","onlyExplicitSourceSilenceAllowsVideoWithoutAudio","queueStateAndLateCancelAreAtomic"},
    prefix+"LibraryUiTest": {"galleryOpensAddSheetAndSettingsWithoutLeavingApp","galleryShowsActualFixtureWithSearchAndProtectedDelete","deniedNotificationShowsUnsentBackgroundClipUntilUserOpensChooser","galleryVisualFixtureDisplaysRealFramesAtSeveralAspectRatios"},
}
all_expected={(cls,test) for cls,tests in expected.items() for test in tests}
started=set()
finished=set()
fields={}
for line in raw.splitlines():
    prefix_status="INSTRUMENTATION_STATUS: "
    if line.startswith(prefix_status):
        key,sep,value=line[len(prefix_status):].partition("=")
        if sep:
            fields[key]=value
    elif line.startswith("INSTRUMENTATION_STATUS_CODE:"):
        code=int(line.split(":",1)[1])
        pair=(fields.get("class"),fields.get("test"))
        if pair not in all_expected:
            raise SystemExit(f"Unexpected instrumentation result {pair}: {code}")
        if code==1:
            if pair in started:
                raise SystemExit(f"Duplicate start {pair}")
            started.add(pair)
        elif code==0 and pair in started and pair not in finished:
            finished.add(pair)
        else:
            raise SystemExit(f"Failed, skipped or duplicate instrumentation {pair}: {code}")
        fields={}
if (started != all_expected or finished != all_expected or
    not re.search(r"^OK \(11 tests\)\s*$",raw,re.M) or
    not re.search(r"^INSTRUMENTATION_CODE: -1\s*$",raw,re.M) or
    re.search(r"INSTRUMENTATION_FAILED|FAILURES!!!|INSTRUMENTATION_RESULT: shortMsg=",raw)):
    raise SystemExit(f"No complete 11/11 instrumentation: started {len(started)}, passed {len(finished)}, missing {all_expected-finished}")
suite=ET.Element("testsuite",name="Android real 16KB",tests="11",failures="0",errors="0",skipped="0")
for cls,test in sorted(finished):
    ET.SubElement(suite,"testcase",classname=cls,name=test)
ET.ElementTree(suite).write(source.with_suffix(".xml"),encoding="utf-8",xml_declaration=True)
print("Actual 16KB instrumentation: 11/11 PASS, exact expected tests")

#!/usr/bin/env python3
"""Print testcase-level details, not only suite count; fixtures contain no private data."""
from pathlib import Path
from xml.etree import ElementTree as ET
reports = Path("app/build/outputs/androidTest-results/connected")
for path in reports.rglob("TEST-*.xml"):
    root = ET.parse(path).getroot()
    for case in root.iter("testcase"):
        fail = case.find("failure")
        err = case.find("error")
        skip = case.find("skipped")
        problem = fail if fail is not None else err
        status = "FAIL" if problem is not None else "SKIP" if skip is not None else "PASS"
        print(f"{status} {case.get('classname')}#{case.get('name')}")
        if problem is not None:
            print((problem.get("message", "") + "\n" + (problem.text or ""))[:10000])

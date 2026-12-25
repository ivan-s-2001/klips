#!/usr/bin/env python3
"""Fail closed unless a reviewed corresponding-source record and its actual archive parts match.
Cryptography verifies integrity, not the legal/source review itself. Never self-certify.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import sys
ROOT = Path(__file__).resolve().parents[1]
p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--commit", required=True)
p.add_argument("--owner", required=True)
p.add_argument("--manifest", type=Path)
p.add_argument("--parts", type=Path)
p.add_argument("--list-parts", action="store_true")
a = p.parse_args()
audit = ROOT / "licenses/native-sources.json"
m = json.loads(audit.read_text())
if m.get("status") != "verified-corresponding-source" or m.get("unresolved") != []:
    raise SystemExit("PUBLIC RELEASE BLOCKED: corresponding native source review is incomplete")
if not a.manifest:
    raise SystemExit("PUBLIC RELEASE BLOCKED: missing reviewed source manifest")
review = json.loads(a.manifest.read_text())
assert review.get("complete") is True
assert review.get("unresolved") == []
assert review.get("reviewedBy") == a.owner
assert review.get("appCommit") == a.commit and re.fullmatch(r"[a-f0-9]{40}", a.commit)
assert review.get("nativeSourceManifestSha256") == hashlib.sha256(audit.read_bytes()).hexdigest()
assert review.get("licenseNoticesComplete") is True
assert review.get("includesBuildScriptsAndPatches") is True
assets = review.get("parts")
assert isinstance(assets, list) and assets
seen = set()
for asset in assets:
    name = asset.get("name", "")
    digest = asset.get("sha256", "")
    size = asset.get("size")
    assert re.fullmatch(r"source-[A-Za-z0-9._-]{1,120}\.(?:tar\.(?:gz|xz|zst)|zip|part[0-9]+)", name)
    assert name not in seen and re.fullmatch(r"[a-f0-9]{64}", digest)
    assert isinstance(size, int) and not isinstance(size, bool) and 0 < size < 2 * 1024**3
    seen.add(name)
    if a.list_parts:
        print(name)
    else:
        assert a.parts
        path = a.parts / name
        assert path.is_file() and path.stat().st_size == size, f"Source archive size mismatch: {name}"
        with path.open("rb") as f:
            assert hashlib.file_digest(f, "sha256").hexdigest() == digest, f"Source archive SHA mismatch: {name}"
if not a.list_parts:
    print("Reviewed corresponding-source bundle integrity verified; this does not replace the owner's source review.")

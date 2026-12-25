#!/usr/bin/env python3
"""Collect candidate source archives by verified SHA-256; does NOT certify completeness.

No extraction of downloaded archives. Default invocation validates the manifest only.
For distribution, complete the unresolved inventory and obtain upstream build provenance.
"""
from pathlib import Path
import argparse
import hashlib
import json
import re
import urllib.parse
import urllib.request
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
M = json.loads((ROOT / "licenses/native-sources.json").read_text())
p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--collect", type=Path, help="directory for candidate sources (optional)")
args = p.parse_args()
unique = {}
for row in M["archives"]:
    digest = row["sha256"]
    assert re.fullmatch(r"[a-f0-9]{64}", digest)
    assert row["recipeHashMatches"] is True
    assert row["recipe"].startswith(M["termux"]["repository"] + "/blob/" + M["termux"]["commit"] + "/")
    assert urllib.parse.urlsplit(row["url"]).scheme in ("http", "https")
    unique[digest] = row
print(f"Verified recipe inventory: {len(M['archives'])} entries, {len(unique)} unique archive hashes")
print("Unresolved:", *M["unresolved"], sep="\n- ")
if not args.collect:
    raise SystemExit(0)

def checksum(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

out = args.collect.resolve()
out.mkdir(parents=True, exist_ok=True)
archives = out / "archives"
archives.mkdir(exist_ok=True)
for digest, row in unique.items():
    filename = Path(urllib.parse.urlsplit(row["url"]).path).name
    if not filename or not re.fullmatch(r"[a-zA-Z0-9._+\-]+", filename):
        filename = "source.archive"
    dest = archives / f"{digest}-{filename}"
    if dest.exists():
        if checksum(dest) != digest:
            raise RuntimeError(f"Existing incorrect checksum: {dest}")
        continue
    with tempfile.NamedTemporaryFile(dir=archives, prefix=".partial-", delete=False) as t:
        temp = Path(t.name)
        try:
            # Two original recipes specify HTTP. Prefer HTTPS and fail closed
            # if it is unavailable; never bypass the hash or fall back to HTTP.
            source_url = row["url"].replace("http://", "https://", 1)
            with urllib.request.urlopen(source_url, timeout=180) as r:
                if urllib.parse.urlsplit(r.geturl()).scheme != "https":
                    raise RuntimeError("Insecure final source URL")
                shutil.copyfileobj(r, t)
            t.close()
            if checksum(temp) != digest:
                raise RuntimeError(f"SHA256 mismatch: {row['name']}")
            temp.rename(dest)
        finally:
            temp.unlink(missing_ok=True)
    print(f"OK {row['package']}: {digest}")

def checkout(repo, commit, dest):
    if not dest.exists():
        subprocess.run(["git", "init", "--quiet", str(dest)], check=True)
        subprocess.run(["git", "-C", str(dest), "fetch", "--depth=1", repo, commit], check=True)
        subprocess.run(["git", "-C", str(dest), "checkout", "--detach", "FETCH_HEAD"], check=True)
    actual = subprocess.check_output(["git", "-C", str(dest), "rev-parse", "HEAD"], text=True).strip()
    if actual != commit:
        raise RuntimeError(f"Wrong source commit: {dest}")
    if subprocess.check_output(["git", "-C", str(dest), "status", "--porcelain"], text=True).strip():
        raise RuntimeError(f"Uncommitted source changes: {dest}")
    print(f"OK source tree {dest.name}: {actual}")

# Exact proposed recipe and wrapper revisions, including build scripts and patches.
checkout(M["termux"]["repository"], M["termux"]["commit"], out / "termux-packages")
checkout(M["upstream"]["repository"], M["upstream"]["commit"], out / "youtubedl-android")
for row in M["extraSourceTags"]:
    destination = out / (row["repository"].rsplit("/", 1)[-1] + "-" + row["tag"])
    checkout(row["repository"], row["commit"], destination)
shutil.copyfile(ROOT / "licenses/native-sources.json", out / "native-sources.json")
shutil.copyfile(ROOT / "licenses/README.md", out / "AUDIT.md")
shutil.copyfile(ROOT / "licenses/yt-dlp-ejs-NOTICES.txt", out / "yt-dlp-ejs-NOTICES.txt")
for filename in ("clang-r530567e-source-info.md", "clang-r522817-source-info.md"):
    shutil.copyfile(ROOT / "licenses" / filename, out / filename)
print("Candidate archive collection complete; unresolved correspondence remains. Do not mark as a public-source certification.")

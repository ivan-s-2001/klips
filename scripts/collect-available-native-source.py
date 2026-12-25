#!/usr/bin/env python3
"""Collect available source evidence, fail closed per checksum/commit; never certify completeness."""
import concurrent.futures
import hashlib
import json
import pathlib
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
import urllib.parse
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[1]
OUT = pathlib.Path(sys.argv[1]).resolve()
OUT.mkdir(parents=True, exist_ok=True)
manifest = json.loads((ROOT / "licenses/native-sources.json").read_text())
archives = OUT / "archives"
trees = OUT / "trees"
notices = OUT / "notices"
for directory in (archives, trees, notices):
    directory.mkdir(exist_ok=True)

def sha(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

def download(row):
    digest = row["sha256"]
    assert re.fullmatch(r"[a-f0-9]{64}", digest) and row["recipeHashMatches"] is True
    assert row["recipe"].startswith(manifest["termux"]["repository"] + "/blob/" + manifest["termux"]["commit"] + "/")
    url = row["url"].replace("http://", "https://", 1)
    assert urllib.parse.urlsplit(url).scheme == "https"
    urls = [url]
    if row["package"] == "libssh":
        # Upstream official download index: https://www.libssh.org/files/0.11/
        urls.append("https://www.libssh.org/files/0.11/libssh-0.11.3.tar.xz")
    if url.startswith("https://mirrors.kernel.org/gnu/"):
        urls.append(url.replace("https://mirrors.kernel.org/gnu/", "https://ftp.gnu.org/gnu/"))
    filename = pathlib.Path(urllib.parse.urlsplit(url).path).name or "source.archive"
    if not re.fullmatch(r"[a-zA-Z0-9._+\-]+", filename):
        filename = "source.archive"
    dest = archives / f"{digest}-{filename}"
    temp = dest.with_suffix(dest.suffix + ".partial")
    result = {"package": row["package"], "expectedSha256": digest, "recipe": row["recipe"], "attempts": []}
    try:
        for attempt in urls:
            run = subprocess.run(["curl","-fsSL","--proto","=https","--proto-redir","=https","--connect-timeout","15","--max-time","90","--retry","0","--output",str(temp),attempt],capture_output=True,text=True)
            if run.returncode:
                result["attempts"].append({"url": attempt, "status": "unavailable", "error": run.stderr.strip()[:400]})
                temp.unlink(missing_ok=True)
                continue
            actual = sha(temp)
            if actual != digest:
                result["attempts"].append({"url": attempt, "status": "checksum-mismatch", "actual": actual})
                temp.unlink(missing_ok=True)
                continue
            temp.rename(dest)
            result.update(status="verified", file=dest.name, size=dest.stat().st_size, url=attempt)
            return result
        return dict(result, status="unavailable-or-mismatch")
    except Exception as exc:
        return dict(result, status="error", error=str(exc))
    finally:
        temp.unlink(missing_ok=True)

def collect_tree(row):
    assert re.fullmatch(r"[a-f0-9]{40}",row["commit"])
    assert urllib.parse.urlsplit(row["repository"]).scheme == "https"
    name = row["repository"].rsplit("/",1)[-1] + "-" + row["tag"]
    assert re.fullmatch(r"[A-Za-z0-9._+-]+",name)
    out = trees / f"{name}-{row['commit']}.tar.gz"
    result = dict(row,name=name)
    try:
        with tempfile.TemporaryDirectory(prefix="klips-source-") as raw:
            temp = pathlib.Path(raw)
            subprocess.run(["git","init","-q",str(temp)],check=True,timeout=10)
            fetch = subprocess.run(["git","-C",str(temp),"-c","http.sslVerify=true","-c","http.lowSpeedLimit=100","-c","http.lowSpeedTime=30","fetch","--depth=1",row["repository"],row["commit"]],capture_output=True,text=True,timeout=180)
            if fetch.returncode:
                return dict(result,status="unavailable",error=fetch.stderr[-800:])
            actual = subprocess.check_output(["git","-C",str(temp),"rev-parse","FETCH_HEAD"],text=True,timeout=10).strip()
            if actual != row["commit"]:
                return dict(result,status="commit-mismatch",actual=actual)
            tree = subprocess.check_output(["git","-C",str(temp),"rev-parse", "FETCH_HEAD^{tree}"],text=True,timeout=10).strip()
            # All blobs are present in an exact commit; git archive needs no checkout, no scripts execute.
            subprocess.run(["git","-C",str(temp),"archive","--format=tar.gz","--prefix="+name+"/","--output="+str(out),actual],check=True,timeout=240)
            result.update(status="verified",tree=tree,file=out.name,size=out.stat().st_size,sha256=sha(out))
            return result
    except Exception as exc:
        out.unlink(missing_ok=True)
        return dict(result,status="error",error=str(exc))

def notice_files(archive, identity):
    # Read only notice bytes from tar/zip. Never extract or execute untrusted paths.
    matches = []
    skipped = []
    max_bytes = 40 * 1024 * 1024
    total = 0
    target = notices / identity
    target.mkdir(exist_ok=True)
    pattern = re.compile(r"^(?:LICENSE|LICENCE|COPYING|COPYRIGHT|NOTICE|PATENTS|AUTHORS)(?:[._ -].*)?$",re.I)
    def save(name,size,read):
        nonlocal total
        basename=pathlib.PurePosixPath(name).name
        if not pattern.fullmatch(basename):
            return
        if size > 2 * 1024 * 1024 or total + size > max_bytes:
            skipped.append({"path":name,"reason":"review limit","size":size})
            return
        data=read()
        if len(data)!=size:
            skipped.append({"path":name,"reason":"size mismatch"})
            return
        filename=hashlib.sha256(name.encode()).hexdigest()[:20]+"-"+re.sub(r"[^a-zA-Z0-9._+-]","_",basename)
        (target/filename).write_bytes(data)
        total+=len(data)
        matches.append({"sourcePath":name,"file":str((target/filename).relative_to(OUT)),"sha256":hashlib.sha256(data).hexdigest(),"size":len(data)})
    try:
        if zipfile.is_zipfile(archive):
            with zipfile.ZipFile(archive) as z:
                for member in z.infolist():
                    if not member.is_dir():
                        save(member.filename,member.file_size,lambda:z.read(member))
        elif tarfile.is_tarfile(archive):
            with tarfile.open(archive,mode="r:*") as t:
                for member in t:
                    if member.isfile():
                        def read():
                            with t.extractfile(member) as f:return f.read()
                        save(member.name,member.size,read)
        else:
            skipped.append({"path":archive.name,"reason":"not an archive (e.g. CA certificate bundle); check recipe notices"})
    except Exception as exc:
        skipped.append({"path":archive.name,"reason":str(exc)})
    return {"artifact":archive.name,"identity":identity,"notices":matches,"unresolved":skipped, "noneFound":not bool(matches)}

def run_parallel(rows,fn,workers,reportname):
    results=[]
    with concurrent.futures.ThreadPoolExecutor(max_workers=workers) as pool:
        futures=[pool.submit(fn,row) for row in rows]
        for task in concurrent.futures.as_completed(futures):
            row=task.result()
            results.append(row)
            print(row["status"],row.get("package",row.get("name")),row.get("size",row.get("error","")),flush=True)
            (OUT/reportname).write_text(json.dumps(sorted(results,key=lambda x:x.get("package",x.get("name"))),indent=2))
    return results

unique={r["sha256"]:r for r in manifest["archives"]}
ar=run_parallel(list(unique.values()),download,6,"archive-results.json")
refs=[{"repository":manifest["termux"]["repository"],"tag":"termux-pinned","commit":manifest["termux"]["commit"]},
      {"repository":manifest["upstream"]["repository"],"tag":"wrapper-pinned","commit":manifest["upstream"]["commit"]}]+manifest["extraSourceTags"]
tr=run_parallel(refs,collect_tree,2,"tree-results.json")
notice_results=[]
for row in ar:
    if row["status"]=="verified":
        notice_results.append(notice_files(archives/row["file"],row["package"]+"-"+row["expectedSha256"][:12]))
for row in tr:
    if row["status"]=="verified":
        notice_results.append(notice_files(trees/row["file"],row["name"]+"-"+row["commit"][:12]))
(OUT/"notice-results.json").write_text(json.dumps(notice_results,indent=2))
shutil.copytree(ROOT/"licenses",OUT/"repo-audit",dirs_exist_ok=True)
shutil.copyfile(ROOT/"THIRD_PARTY.md",OUT/"THIRD_PARTY.md")
shutil.copyfile(ROOT/"LICENSE",OUT/"PROJECT-LICENSE.txt")
shutil.copyfile(pathlib.Path(__file__),OUT/"collector.py")
summary={
    "status":"partial-collection-not-a-corresponding-source-attestation",
    "archiveTotal":len(ar),"archiveVerified":sum(x["status"]=="verified" for x in ar),
    "archiveFailures":[x for x in ar if x["status"]!="verified"],
    "treeTotal":len(tr),"treeVerified":sum(x["status"]=="verified" for x in tr),
    "treeFailures":[x for x in tr if x["status"]!="verified"],
    "noticeFiles":sum(len(x["notices"]) for x in notice_results),
    "noticeGaps":[{"artifact":x["artifact"],"noneFound":x["noneFound"],"unresolved":x["unresolved"]} for x in notice_results if x["noneFound"] or x["unresolved"]],
    "unresolved":manifest["unresolved"],
    "publicReleaseAllowed":False
}
(OUT/"COLLECTION-REPORT.json").write_text(json.dumps(summary,indent=2))
print("COLLECTION SUMMARY",json.dumps(summary),flush=True)

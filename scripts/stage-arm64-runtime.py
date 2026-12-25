#!/usr/bin/env python3
"""Stage source-built ARM64 runtime, without any prebuilt upstream native AAR.
All input release bundles and selected Debian packages are SHA-pinned. Extract
only reviewed native closure, stdlib/PyCryptodome, Mutagen, and TLS config.
Never build or publish APK, and never label this a tested Android runtime.
Linux readelf, Python 3.12+ and /proc/self/fd required.
"""
import argparse, collections, hashlib, io, json, os, pathlib, posixpath, re
import stat, subprocess, tarfile, zipfile

ARG=argparse.ArgumentParser(description=__doc__)
ARG.add_argument("--manifest",type=pathlib.Path,required=True)
ARG.add_argument("--python-bundle",type=pathlib.Path,required=True)
ARG.add_argument("--ffmpeg-bundle",type=pathlib.Path,required=True)
ARG.add_argument("--glob-bundle",type=pathlib.Path)
ARG.add_argument("--mutagen",type=pathlib.Path,required=True)
ARG.add_argument("--out",type=pathlib.Path)
ARG.add_argument("--verify-only",action="store_true")
args=ARG.parse_args()
M=json.loads(args.manifest.read_text())
assert M["abi"]=="arm64-v8a"
assert M["termuxCommit"]=="8ddd9a7fc8e06330545487d81bb7591cb40f1aa6"
assert M["builderDigest"]=="sha256:670ab362bcc1d35872370544e2df3d413fb227c9ac15bbb28caa88eb65938dd8"
assert args.verify_only or (M["status"]=="staging-inputs-complete" and args.out is not None)
# Source notices are SHA-pinned in the actual repository; Gradle copies them
# into app license assets. Do not silently stage missing or changed notices.
for item in M.get("sourceNoticeFiles",[]):
    p=pathlib.PurePosixPath(item["path"])
    assert not p.is_absolute() and ".." not in p.parts
    b=(args.manifest.resolve().parent.parent / p).read_bytes()
    assert hashlib.sha256(b).hexdigest()==item["sha256"],item["path"]
paths={"python":args.python_bundle,"ffmpeg":args.ffmpeg_bundle}
if args.glob_bundle:paths["glob"]=args.glob_bundle
assert set(paths)==set(M["bundles"])
source_date=(2025,9,27,0,0,0)
prefix="data/data/com.termux/files/usr/"
files={}; links={}; elf={}; licenses={}; owners={}
def sha(b):return hashlib.sha256(b).hexdigest()
def safe_path(name):
    p=pathlib.PurePosixPath(name)
    return not p.is_absolute() and ".." not in p.parts
def ar(data):
    assert data[:8]==b"!<arch>\n"
    pos=8; out={}
    while pos<len(data):
        head=data[pos:pos+60];assert head[58:60]==b"`\n"
        name=head[:16].decode().strip().rstrip("/")
        size=int(head[48:58].decode())
        pos+=60;assert name not in out
        out[name]=data[pos:pos+size];pos+=size+(size%2)
    assert pos==len(data)
    return out
def one_ar_member(a,starts):
    found=[v for k,v in a.items() if k.startswith(starts)]
    assert len(found)==1,starts
    return found[0]
def readelf(data):
    fd=os.memfd_create("klips-runtime-elf")
    try:
        with os.fdopen(os.dup(fd),"wb") as f:f.write(data)
        raw=subprocess.check_output(["readelf","-h","-lW","-d",f"/proc/self/fd/{fd}"],
            pass_fds=(fd,),text=True,stderr=subprocess.DEVNULL)
    finally:os.close(fd)
    needed=re.findall(r"\(NEEDED\).*?\[(.*?)\]",raw)
    soname=re.findall(r"\(SONAME\).*?\[(.*?)\]",raw)
    align=[int(line.split()[-1],16) for line in raw.splitlines() if line.strip().startswith("LOAD ")]
    machine=re.search(r"Machine:\s+(.*)",raw).group(1).strip()
    return dict(needed=needed,soname=soname[0] if soname else None,align=min(align) if align else None,machine=machine)
# Preserve package build correspondence as a report, without copying old runtime.
for group,path in paths.items():
    expected=M["bundles"][group]
    with path.open("rb") as f:
        assert hashlib.file_digest(f,"sha256").hexdigest()==expected["sha256"]
    assert path.stat().st_size==expected["size"]
    with tarfile.open(path) as t:
        members=t.getmembers()
        assert len(members)<1000
        assert all(safe_path(m.name) and (m.isfile() or m.isdir()) for m in members)
        assert t.extractfile("./termux-commit.txt").read().decode().strip()==M["termuxCommit"]
        assert t.extractfile("./builder-image-digest.txt").read().decode().strip()==M["builderDigest"]
        assert b"28.2.13676358" in t.extractfile("./ndk-source.properties").read()
        assert sha(t.extractfile("./termux-recipe.patch").read())==expected["recipePatchSha256"]
        sums={line.split(None,1)[1].strip().removeprefix("debs/"):line.split()[0]
              for line in t.extractfile("./internal-debs-SHA256SUMS").read().decode().splitlines()}
        for package,p in M["packages"].items():
            if p["bundle"]!=group:continue
            base=p["filename"];assert safe_path(base) and "/" not in base
            data=t.extractfile("./debs/"+base).read()
            assert sha(data)==p["sha256"]==sums[base]
            a=ar(data)
            with tarfile.open(fileobj=io.BytesIO(one_ar_member(a,"control.tar"))) as ct:
                control=[ct.extractfile(x).read().decode() for x in ct.getmembers() if x.name.lstrip("./")=="control"]
            assert len(control)==1
            meta={line.split(": ",1)[0]:line.split(": ",1)[1] for line in control[0].splitlines()
                  if ": " in line and not line.startswith(" ")}
            assert (meta["Package"],meta["Version"],meta["Architecture"])==(package,p["version"],p["arch"])
            with tarfile.open(fileobj=io.BytesIO(one_ar_member(a,"data.tar"))) as dt:
                for ent in dt.getmembers():
                    n=ent.name.removeprefix("./")
                    assert safe_path(n)
                    if not n.startswith(prefix):continue
                    rel=n[len(prefix):]
                    if ent.isdir():continue
                    if re.search(r"/(?:LICENSE|COPYING|NOTICE|copyright)(?:[./_-]|$)",rel,re.I) and ent.isfile():
                        licenses[(package,rel)]=dt.extractfile(ent).read()
                    # Restrict to actual runtime package locations before loading data.
                    if not (rel.startswith(("lib/","etc/")) or rel in ("bin/ffmpeg","bin/ffprobe","bin/python3.12","bin/qjs")):continue
                    if rel in owners:raise SystemExit("Package file collision: "+rel)
                    owners[rel]=package
                    if ent.issym():
                        links[rel]=ent.linkname
                        continue
                    if not ent.isfile():raise SystemExit("Unsupported runtime file type "+rel)
                    b=dt.extractfile(ent).read();files[rel]=(b,ent.mode)
                    if b.startswith(b"\x7fELF"):
                        info=readelf(b);info.update(package=package,sha256=sha(b),size=len(b))
                        elf[rel]=info

def resolve(p):
    seen=set()
    while p in links and p not in seen:
        seen.add(p);target=links[p]
        if target.startswith("/"+prefix):p=target.removeprefix("/"+prefix)
        elif target.startswith("/"):return None
        else:p=posixpath.normpath(posixpath.join(posixpath.dirname(p),target))
        if not safe_path(p):return None
    return p if p in files else None
providers=collections.defaultdict(set)
for path,e in elf.items():
    if e["soname"]:providers[e["soname"]].add(path)
    providers[path.rsplit("/",1)[-1]].add(path)
for p in links:
    q=resolve(p)
    if q in elf:providers[p.rsplit("/",1)[-1]].add(q)
executables={"bin/python3.12":"libpython.so","bin/qjs":"libqjs.so","bin/ffmpeg":"libffmpeg.so","bin/ffprobe":"libffprobe.so"}
assert set(executables).issubset(elf)
roots=[p for p in elf if p in executables or p.startswith(("lib/python3.12/lib-dynload/","lib/python3.12/site-packages/Cryptodome/","lib/ossl-modules/"))]
system=set(M["androidSystemLibraries"])
missing=collections.defaultdict(list); closure=set();pending=list(roots)
while pending:
    p=pending.pop()
    if p in closure:continue
    closure.add(p)
    for n in elf[p]["needed"]:
        choices=providers[n]
        if len(choices)>1:raise SystemExit("Ambiguous native dependency "+n+": "+str(choices))
        if not choices:
            if n not in system:missing[n].append(p)
        else:pending.extend(choices)
for p in closure:
    e=elf[p]
    assert e["machine"]=="AArch64" and e["align"] is not None and e["align"]>=16384, (p,e)
assert all("libandroid-stub"!=elf[p]["package"] for p in closure)
report={"status":"native-static-review-only","roots":len(roots),"elfCount":len(closure),
        "missing":dict(missing),"nativeProviders":sorted({elf[p]["package"] for p in closure}),
        "elfInventory":{p:elf[p] for p in sorted(closure)},"systemLibrariesUsed":sorted({n for p in closure for n in elf[p]["needed"] if n in system and not providers[n]}),
        "sourceInputs":M["bundles"],"packages":M["packages"],"noticePaths":sorted(f"{p}/{n}" for p,n in licenses),
        "sourceComponents":M.get("sourceComponents",{}),"sourceNoticeFiles":M.get("sourceNoticeFiles",[]),
        "deviceRuntimeVerified":False,"publicReleaseAllowed":False}
print("ROOTS",len(roots),"CLOSURE",len(closure),"PROVIDERS",report["nativeProviders"],"MISSING",dict(missing),"SYSTEM",report["systemLibrariesUsed"])
if missing:
    assert args.verify_only, "Cannot stage incomplete dependency closure"
    assert set(missing)==set(M.get("knownMissing",[])), "Unexpected missing dependencies"
    sys_exit=0
elif args.verify_only:sys_exit=0
else:
    # Separate FFmpeg-specific libs from common/Python libs; wrapper's LD_LIBRARY_PATH
    # already includes Python/usr/lib before FFmpeg/usr/lib. No duplicate native libs.
    out=args.out.resolve()
    assert not out.exists() and out!=pathlib.Path("/") and not out.is_symlink()
    out.mkdir(parents=True)
    jni=out/"jni"/"arm64-v8a";jni.mkdir(parents=True)
    entries={"python":{},"ffmpeg":{}}
    def add_regular(group,path,data,mode):
        assert safe_path(path) and path not in entries[group]
        entries[group][path]=(data,mode,False)
    for path in closure:
        if path in executables:
            (jni/executables[path]).write_bytes(files[path][0])
        else:
            group="ffmpeg" if elf[path]["package"] in ("ffmpeg","libandroid-glob") else "python"
            add_regular(group,path,*files[path])
    # Keep uncompiled stdlib and pure modules/data; do not ship build metadata,
    # Tk GUI, pip, static libs, host tools, or arbitrary other package files.
    for rel,(data,mode) in files.items():
        if rel in closure:continue
        if rel.startswith("lib/python3.12/"):
            if rel.startswith("lib/python3.12/config-") or re.search(r"/(?:tkinter|idlelib|turtledemo)/|/turtle(?:\.|/)",rel):continue
            if data.startswith(b"\x7fELF"):raise SystemExit("Unreviewed native stdlib object "+rel)
            if rel.endswith((".a",".o")):continue
            add_regular("python",rel,data,mode)
        elif rel in ("etc/tls/cert.pem","etc/tls/openssl.cnf","etc/inputrc"):
            add_regular("python",rel,data,mode)
    assert "etc/tls/cert.pem" in entries["python"]
    assert sha(entries["python"]["etc/tls/cert.pem"][0])=="f290e6acaf904a4121424ca3ebdd70652780707e28e8af999221786b86bb1975"
    # Add aliases, normalized relative to actual staged bytes (never escaping).
    for rel in links:
        resolved=resolve(rel)
        if resolved not in closure or rel in executables or not rel.startswith("lib/"):continue
        group="ffmpeg" if elf[resolved]["package"] in ("ffmpeg","libandroid-glob") else "python"
        target=posixpath.relpath(resolved,posixpath.dirname(rel))
        assert posixpath.normpath(posixpath.join(posixpath.dirname(rel),target))==resolved
        assert rel not in entries[group];entries[group][rel]=(target.encode(),0o777,True)
    # Mutagen from exact source tree, no prebuilt wheels.
    mut=args.mutagen.resolve()
    assert subprocess.check_output(["git","-C",str(mut),"rev-parse","HEAD"],text=True).strip()=="e38a475b4e00e248e04c50901d75b526464550d3"
    assert not subprocess.check_output(["git","-C",str(mut),"status","--porcelain"],text=True).strip()
    for path in sorted((mut/"mutagen").rglob("*")):
        if path.is_file() and not path.is_symlink() and "__pycache__" not in path.parts:
            rel="lib/python3.12/site-packages/mutagen/"+path.relative_to(mut/"mutagen").as_posix()
            add_regular("python",rel,path.read_bytes(),0o644)
    # Write fixed ZIP metadata and explicit parent directories so upstream
    # Android unzip implementation creates parents before symlinks.
    def zip_runtime(path,items):
        dirs={"usr"}
        for n in items:
            p=pathlib.PurePosixPath("usr/"+n)
            dirs.update(str(parent) for parent in p.parents if str(parent)!=".")
        with zipfile.ZipFile(path,"w",compression=zipfile.ZIP_DEFLATED,compresslevel=9) as z:
            for d in sorted(dirs,key=lambda s:(s.count("/"),s)):
                zi=zipfile.ZipInfo(d+"/",source_date);zi.create_system=3;zi.external_attr=(stat.S_IFDIR|0o755)<<16|0x10;z.writestr(zi,b"")
            for n,(b,mode,symlink) in sorted(items.items()):
                zi=zipfile.ZipInfo("usr/"+n,source_date);zi.create_system=3
                zi.external_attr=((stat.S_IFLNK if symlink else stat.S_IFREG)|(mode&0o777))<<16
                if not symlink:zi.compress_type=zipfile.ZIP_DEFLATED
                z.writestr(zi,b)
        with zipfile.ZipFile(path) as z:assert z.testzip() is None
    zip_runtime(jni/"libpython.zip.so",entries["python"])
    zip_runtime(jni/"libffmpeg.zip.so",entries["ffmpeg"])
    # Required SONAME aliases must resolve within staged archives, not merely
    # exist in original Debian packages. Cross-archive lookup is allowed.
    staged={n for items in entries.values() for n in items}
    for path in closure:
        for n in elf[path]["needed"]:
            if n in system and not providers[n]:continue
            assert "lib/"+n in staged or n in {q.rsplit("/",1)[-1] for q in staged},(path,n)
    for (pkg,rel),b in licenses.items():
        p=out/"package-notices"/pkg/rel;p.parent.mkdir(parents=True,exist_ok=True);p.write_bytes(b)
    for name in ("COPYING","COPYING.txt","LICENSE","LICENSE.txt"):
        if (mut/name).is_file():
            p=out/"package-notices"/"mutagen"/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_bytes((mut/name).read_bytes())
    # Native-only AAR staging, NOT the old binary wrapper; source wrapper must
    # be built separately or replaced by an audited in-app process runner.
    (out/"AndroidManifest.xml").write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="app.falseheat.clips.runtime"/>\n')
    report["jni"]={}
    for path in sorted(jni.iterdir()):
        report["jni"][path.name]={"size":path.stat().st_size,"sha256":sha(path.read_bytes())}
    report["zipEntryCounts"]={k:len(v) for k,v in entries.items()}
    report["status"]="arm64-native-staging-only"
    (out/"RUNTIME-REVIEW.json").write_text(json.dumps(report,indent=2,sort_keys=True)+"\n")
    print(json.dumps({k:report[k] for k in ("status","roots","elfCount","jni","zipEntryCounts","systemLibrariesUsed","publicReleaseAllowed")},indent=2))
    sys_exit=0
raise SystemExit(sys_exit)

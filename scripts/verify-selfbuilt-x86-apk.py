#!/usr/bin/env python3
"""Verify INTERNAL x86_64 APK native staging/asset identity, not runtime."""
import argparse,hashlib,io,json,os,pathlib,re,stat,subprocess,zipfile
p=argparse.ArgumentParser(description=__doc__);p.add_argument("--apk",required=True,type=pathlib.Path);p.add_argument("--staging",required=True,type=pathlib.Path);p.add_argument("--layout",required=True,type=pathlib.Path);p.add_argument("--out",required=True,type=pathlib.Path);args=p.parse_args()
r=json.loads((args.staging/"RUNTIME-REVIEW.json").read_text())
layout=json.loads(args.layout.read_text())
assert r["elfCount"]==148 and r["missing"]=={} and r["publicReleaseAllowed"] is False
jni=r["jni"];archive_aliases=0
for name in ("libpython.zip.so","libffmpeg.zip.so"):
    with zipfile.ZipFile(args.staging/"jni"/"x86_64"/name) as z:
        assert z.testzip() is None
        actual={e.filename:z.read(e).decode() for e in z.infolist() if stat.S_ISLNK(e.external_attr>>16)}
    assert actual==layout[name]["aliases"] and layout[name]["sha256"]==jni[name]["sha256"]
    archive_aliases+=len(actual)
assert archive_aliases==53
for name in ("libpython.so","libffmpeg.so","libffprobe.so","libqjs.so"):
    assert layout["executables"][name]==jni[name]["sha256"]
with zipfile.ZipFile(args.apk) as z:
    assert z.testzip() is None
    names=z.namelist()
    assert len(names)==len(set(names))
    native=[n for n in names if n.startswith("lib/") and n.endswith(".so")]
    assert native and all(n.startswith("lib/x86_64/") for n in native)
    assert {"lib/x86_64/"+name for name in jni}.issubset(native)
    extras=set(native)-{"lib/x86_64/"+name for name in jni}
    # AndroidX Compose graphics path is a separate open-source UI dependency,
    # never part of the downloader. No additional unreviewed native runtime.
    assert extras.issubset({"lib/x86_64/libandroidx.graphics.path.so"}),extras
    checked={}
    for n in native:
        data=z.read(n);h=hashlib.sha256(data).hexdigest();name=n.rsplit("/",1)[-1]
        if name in jni:
            assert h==jni[name]["sha256"] and len(data)==jni[name]["size"],n
        if data.startswith(b"\x7fELF"):
            fd=os.memfd_create("apk-elf")
            try:
                with os.fdopen(os.dup(fd),"wb") as f:f.write(data)
                raw=subprocess.check_output(["readelf","-h","-lW",f"/proc/self/fd/{fd}"],pass_fds=(fd,),text=True,stderr=subprocess.DEVNULL)
            finally:os.close(fd)
            assert re.search(r"Machine:\s+Advanced Micro Devices X86-64",raw),n
            align=[int(l.split()[-1],16) for l in raw.splitlines() if l.strip().startswith("LOAD ")]
            assert align,n
            checked[n]={"sha256":h,"bytes":len(data),"minLoadAlignment":min(align)}
            assert min(align)>=(16384 if name in jni else 4096),(n,min(align))
        else:
            assert name in ("libpython.zip.so","libffmpeg.zip.so")
            with zipfile.ZipFile(io.BytesIO(data)) as zz:assert zz.testzip() is None
            checked[n]={"sha256":h,"bytes":len(data),"nestedZipCRC":"pass"}
    assert hashlib.sha256(z.read("assets/yt-dlp")).hexdigest()=="64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf"
    assert not any(n.startswith("res/raw/") and ("ytdlp" in n.lower() or "yt-dlp" in n.lower()) for n in names)
    assert json.loads(z.read("assets/selfbuilt-runtime-layout.json"))==layout
    assert "assets/licenses/x86-runtime-inputs.generated.json" in names
    # Actual source-compiled classes present; app does not import native Maven AAR.
    dex=[z.read(n) for n in names if re.fullmatch(r"classes\d*\.dex",n)]
    for s in ("YoutubeDL","YoutubeDLRequest","RuntimeArchive"):
        descriptor=("Lcom/yausername/youtubedl_android/"+s+";").encode()
        assert any(descriptor in d for d in dex),s
with args.apk.open("rb") as f:apk_sha=hashlib.file_digest(f,"sha256").hexdigest()
summary={"status":"internal-debug-apk-static-verified","apkSHA256":apk_sha,"apkBytes":args.apk.stat().st_size,"abis":["x86_64"],"sourceBuiltRuntimeFiles":6,"nestedELFs":r["elfCount"],"nestedAliases":archive_aliases,"nativeEntries":checked,"additionalUiNativeLibraries":sorted(extras),"deviceRuntimeVerified":False,"publicReleaseAllowed":False}
args.out.write_text(json.dumps(summary,indent=2,sort_keys=True)+"\n")
print(json.dumps(summary,indent=2,sort_keys=True))

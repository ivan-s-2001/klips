#!/usr/bin/env python3
"""Verify immutable upstream AAR; build/verify a derivative with only five rebuilt WebP ELF per 64-bit ABI."""
import argparse
import hashlib
import io
import json
from pathlib import Path
import re
import subprocess
import tempfile
import zipfile

ORIGINAL = "0a87ffa6cf912b0fe76c1a99b9107f543ee2f247935fae2c71f0822eb7bc5f49"
WEBP_SOURCE = "93a852c2b3efafee3723efd4636de855b46f9fe1efddd607e1f42f60fc8f2136"
ABIS = ("arm64-v8a", "x86_64")
LIBRARIES = ("libsharpyuv.so", "libwebp.so", "libwebpdecoder.so", "libwebpdemux.so", "libwebpmux.so")
PATCHED = {f"jni/{abi}/libffmpeg.zip.so": abi for abi in ABIS}
INNER = {f"usr/lib/{name}": name for name in LIBRARIES}
SYSTEM = {"libc.so", "libm.so", "libdl.so"}
SERIAL = {"sourceVersion":"libwebp 1.6.0","sourceSha256":WEBP_SOURCE,
          "termuxCommit":"8ddd9a7fc8e06330545487d81bb7591cb40f1aa6",
          "patchGitBlobs":{"disable-check-cpufeatures.patch":"7a7f441171dd52d574b60d4d12695a1c64b088a3",
                           "libwebp-1.3.1-pkgconfig-files.patch":"99912a70dc0d94248c1a2c7740d5b81e6cc46477"},
          "ndk":"r28c 28.2.13676358","ndkSha256":"dfb20d396df28ca02a8c708314b814a4d961dc9074f9a161932746f815aa552f",
          "cmake":"3.31.6","cmakeSha256":"5a1133ff103c71eb5120e2cc3de922733e7d8a26a98ae716397e8676adb367bf",
          "androidPlatform":24,"compilerFlags":"Release; shared; WEBP_ENABLE_SWAP_16BIT_CSP=ON; max-page-size=16384; no-undefined"}

def sha(data): return hashlib.sha256(data).hexdigest()

def elf_info(data, path):
    path.write_bytes(data)
    def readelf(*args):
        return subprocess.check_output(["readelf", *args, str(path)], text=True)
    dynamic=readelf("-d")
    soname=re.findall(r"Library soname: \[([^\]]+)\]", dynamic)
    needed=set(re.findall(r"Shared library: \[([^\]]+)\]", dynamic))
    header=readelf("-h")
    machine=re.search(r"Machine:\s*(.+)", header).group(1).strip()
    if "ELF64" not in header: raise ValueError(f"{path.name}: not ELF64")
    exports=set()
    for line in readelf("--dyn-syms","--wide").splitlines():
        fields=line.split()
        if len(fields) >= 8 and fields[0].endswith(":") and fields[4] in ("GLOBAL","WEAK") and fields[5] in ("DEFAULT","PROTECTED") and fields[6] != "UND":
            exports.add(fields[7])
    aligns=[int(line.split()[-1], 16) for line in readelf("-lW").splitlines() if line.strip().startswith("LOAD ")]
    if not aligns: raise ValueError(f"{path.name}: missing LOAD")
    return machine,soname,needed,exports,min(aligns)

def verify_library(abi, name, old, new, available, tmp):
    if old == new: raise ValueError(f"{abi}/{name}: replacement identical to original")
    a=elf_info(old,tmp/"old.so"); b=elf_info(new,tmp/"new.so")
    if a[0] != b[0] or a[1] != b[1] or b[1] != [name]: raise ValueError(f"{abi}/{name}: ABI or SONAME mismatch")
    if a[3] != b[3]: raise ValueError(f"{abi}/{name}: exported symbol mismatch")
    if not a[2] <= b[2] or not (b[2]-a[2]) <= (SYSTEM | {"libsharpyuv.so"}): raise ValueError(f"{abi}/{name}: unsafe new dependencies")
    if not b[2] <= (available | SYSTEM): raise ValueError(f"{abi}/{name}: unresolved library dependency")
    if b[4] < 16384: raise ValueError(f"{abi}/{name}: LOAD alignment {b[4]}")
    return {"oldSha256":sha(old),"newSha256":sha(new),"machine":b[0],"soname":b[1][0],
            "oldNeeded":sorted(a[2]),"newNeeded":sorted(b[2]),"exportsExact":True,"exportsCount":len(b[3]),
            "oldMinLoadAlign":a[4],"newMinLoadAlign":b[4]}

def verify_zip_original_and_derived(original, derived):
    report={}
    with zipfile.ZipFile(original) as a, zipfile.ZipFile(derived) as b, tempfile.TemporaryDirectory() as work:
        if a.namelist() != b.namelist(): raise ValueError("AAR entry list differs")
        for entry in a.namelist():
            old=a.read(entry); new=b.read(entry)
            if a.getinfo(entry).external_attr != b.getinfo(entry).external_attr: raise ValueError(f"AAR metadata differs: {entry}")
            if entry not in PATCHED:
                if old != new: raise ValueError(f"Unapproved AAR replacement: {entry}")
                continue
            abi=PATCHED[entry]
            with zipfile.ZipFile(io.BytesIO(old)) as innerA, zipfile.ZipFile(io.BytesIO(new)) as innerB:
                if innerA.namelist() != innerB.namelist(): raise ValueError(f"Nested entry list differs: {abi}")
                if not set(INNER) <= set(innerA.namelist()): raise ValueError(f"Missing original library in {abi}")
                available={Path(n).name for n in innerB.namelist() if n.startswith("usr/lib/")}
                report[abi]={}
                for n in innerA.namelist():
                    if innerA.getinfo(n).external_attr != innerB.getinfo(n).external_attr: raise ValueError(f"Nested metadata differs: {abi}/{n}")
                    oldlib=innerA.read(n); newlib=innerB.read(n)
                    if n not in INNER:
                        if oldlib != newlib: raise ValueError(f"Unapproved nested replacement: {abi}/{n}")
                    else:
                        report[abi][INNER[n]]=verify_library(abi,INNER[n],oldlib,newlib,available,Path(work))
    return report

def repack(original,derived,libs):
    with zipfile.ZipFile(original) as source,zipfile.ZipFile(derived,"w",compression=zipfile.ZIP_DEFLATED,compresslevel=9) as target:
        target.comment=source.comment
        for info in source.infolist():
            data=source.read(info.filename)
            if info.filename in PATCHED:
                abi=PATCHED[info.filename]; output=io.BytesIO()
                with zipfile.ZipFile(io.BytesIO(data)) as a,zipfile.ZipFile(output,"w",compression=zipfile.ZIP_DEFLATED,compresslevel=9) as b:
                    b.comment=a.comment
                    for member in a.infolist():
                        replacement=(libs/abi/INNER[member.filename]).read_bytes() if member.filename in INNER else a.read(member.filename)
                        b.writestr(member,replacement)
                data=output.getvalue()
            target.writestr(info,data)

p=argparse.ArgumentParser(description=__doc__)
p.add_argument("--original",required=True,type=Path);p.add_argument("--derived",required=True,type=Path)
p.add_argument("--libs",type=Path);p.add_argument("--verify-only",action="store_true")
p.add_argument("--manifest",type=Path);p.add_argument("--verify-apk",type=Path)
a=p.parse_args()
with a.original.open("rb") as file:
    if hashlib.file_digest(file,"sha256").hexdigest()!=ORIGINAL: raise SystemExit("Upstream AAR SHA mismatch")
if not a.verify_only:
    if not a.libs: raise SystemExit("Missing rebuilt WebP directory")
    a.derived.parent.mkdir(parents=True,exist_ok=True)
    repack(a.original,a.derived,a.libs)
report=verify_zip_original_and_derived(a.original,a.derived)
with a.derived.open("rb") as file: derivedSha=hashlib.file_digest(file,"sha256").hexdigest()
result={**SERIAL,"upstreamAarSha256":ORIGINAL,"derivativeAarSha256":derivedSha,"patched":report}
if a.verify_apk:
    with zipfile.ZipFile(a.verify_apk) as apk,zipfile.ZipFile(a.derived) as derived:
        for entry,abi in PATCHED.items():
            n=f"lib/{abi}/libffmpeg.zip.so"
            if apk.read(n) != derived.read(entry): raise ValueError(f"APK did not include audited derivative: {abi}")
    result["apkContainsExactDerivative"]=True
if a.manifest: a.manifest.write_text(json.dumps(result,indent=2)+"\n")
print(f"Verified AAR derivative {derivedSha}; {sum(map(len,report.values()))} patched 16-KB ELF; all other entries unchanged.")
for abi,items in report.items():
    for name,item in items.items():
        print(f"{abi}/{name}: SONAME {item['soname']}, exports={item['exportsCount']} exact, LOAD={item['newMinLoadAlign']}, NEEDED={','.join(item['newNeeded'])}")

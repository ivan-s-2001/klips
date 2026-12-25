#!/usr/bin/env python3
"""Independent static verification of staged ABI-specific runtime artifacts."""
import argparse,hashlib,json,os,pathlib,posixpath,re,stat,subprocess,zipfile
p=argparse.ArgumentParser(description=__doc__);p.add_argument("directory",type=pathlib.Path);args=p.parse_args()
root=args.directory
report=json.loads((root/"RUNTIME-REVIEW.json").read_text())
assert report["status"]=="x86_64-native-staging-only" and report["publicReleaseAllowed"] is False
jni=root/"jni/x86_64";actual={};syms={};regular=set();entries=0
mapping={"libpython.so":"bin/python3.12","libffmpeg.so":"bin/ffmpeg","libffprobe.so":"bin/ffprobe","libqjs.so":"bin/qjs"}
assert {x.name for x in jni.iterdir()}==set(report["jni"])
for path in jni.iterdir():
    b=path.read_bytes()
    assert hashlib.sha256(b).hexdigest()==report["jni"][path.name]["sha256"]
    assert len(b)==report["jni"][path.name]["size"]
    if not path.name.endswith(".zip.so"):
        actual[mapping[path.name]]=b;continue
    with zipfile.ZipFile(path) as z:
        assert z.testzip() is None
        for e in z.infolist():
            if e.is_dir():continue
            entries+=1;assert e.filename.startswith("usr/") and ".." not in e.filename.split("/")
            q=e.filename[4:];b=z.read(e)
            assert q not in regular and q not in syms
            if stat.S_ISLNK(e.external_attr>>16):
                s=b.decode();assert not s.startswith("/")
                syms[q]=posixpath.normpath(posixpath.join(posixpath.dirname(q),s));continue
            regular.add(q)
            if b.startswith(b"\x7fELF"):actual[q]=b
for q,s in syms.items():assert s in regular,(q,s)
assert set(actual)==set(report["elfInventory"])
for q,b in actual.items():
    e=report["elfInventory"][q];assert hashlib.sha256(b).hexdigest()==e["sha256"]
    fd=os.memfd_create("staged-elf")
    try:
        with os.fdopen(os.dup(fd),"wb") as f:f.write(b)
        raw=subprocess.check_output(["readelf","-h","-lW","-d",f"/proc/self/fd/{fd}"],pass_fds=(fd,),text=True,stderr=subprocess.DEVNULL)
    finally:os.close(fd)
    assert re.search(r"Machine:\s+Advanced Micro Devices X86-64",raw)
    loads=[int(l.split()[-1],16) for l in raw.splitlines() if l.strip().startswith("LOAD ")]
    assert loads and min(loads)>=16384
    assert re.findall(r"\(NEEDED\).*?\[(.*?)\]",raw)==e["needed"]
    assert not any(x in q for x in ("glib-cross","libandroid-stub","_tkinter"))
print("POST-STAGING PASS:",len(actual),"ELFs exact SHA/ABI/NEEDED, min LOAD >=16KB,",len(syms),"safe symlinks,",len(regular),"regular zip files;",entries,"zip file+link entries")

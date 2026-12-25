#!/usr/bin/env python3
"""Stage a candidate wrapper runtime from own source-built .deb outputs + reviewed lists.
Not an APK/AAR publisher. Never mass-extract unreviewed packages into an app.
"""
import argparse,hashlib,os,pathlib,re,shutil,stat,subprocess,time,zipfile
p=argparse.ArgumentParser(description=__doc__)
p.add_argument("--build",required=True,type=pathlib.Path)
p.add_argument("--python-list",required=True,type=pathlib.Path,help="one reviewed runtime .deb basename per line")
p.add_argument("--ffmpeg-list",required=True,type=pathlib.Path,help="one reviewed runtime .deb basename per line")
p.add_argument("--mutagen",required=True,type=pathlib.Path,help="clean exact Mutagen source tree")
p.add_argument("--out",required=True,type=pathlib.Path)
args=p.parse_args()
build=args.build.resolve();out=args.out.resolve()
if out.exists() or out==build or build in out.parents:raise SystemExit("Use a new independent output directory")
mode=(build/"build-mode").read_text().strip()
assert mode in ("full","narrow")
assert (build/"termux-commit.txt").read_text().strip()=="8ddd9a7fc8e06330545487d81bb7591cb40f1aa6"
assert re.fullmatch(r"sha256:[a-f0-9]{64}",(build/"builder-image-digest.txt").read_text().strip())
mut=args.mutagen.resolve()
assert subprocess.check_output(["git","-C",str(mut),"rev-parse","HEAD"],text=True).strip()=="e38a475b4e00e248e04c50901d75b526464550d3"
assert not subprocess.check_output(["git","-C",str(mut),"status","--porcelain"],text=True).strip()
sums={}
for line in (build/"debs-SHA256SUMS").read_text().splitlines():
    digest,name=line.split(None,1)
    basename=pathlib.Path(name.strip()).name
    assert re.fullmatch(r"[a-f0-9]{64}",digest)
    if basename in sums:raise SystemExit("Duplicate package basename")
    sums[basename]=digest

def selected(path):
    names=[line.strip() for line in path.read_text().splitlines() if line.strip() and not line.startswith("#")]
    assert names and len(names)==len(set(names))
    for name in names:
        if not re.fullmatch(r"[A-Za-z0-9._+~:-]+\.deb",name) or name not in sums:raise SystemExit("Unreviewed package "+name)
        source=build/"debs"/name
        with source.open("rb") as f:actual=hashlib.file_digest(f,"sha256").hexdigest()
        if actual!=sums[name]:raise SystemExit("Package SHA mismatch "+name)
    return names
py_names=selected(args.python_list);ff_names=selected(args.ffmpeg_list)
out.mkdir(parents=True)
for label,names in (("python",py_names),("ffmpeg",ff_names)):
    stage=out/("stage-"+label);stage.mkdir()
    for name in names:
        subprocess.run(["dpkg-deb","-x",str(build/"debs"/name),str(stage)],check=True)
    prefix=stage/"data/data/com.termux/files/usr"
    if not prefix.is_dir():raise SystemExit("Unexpected compiled prefix")
    if label=="python":
        for local,filename in (("python3.12","libpython.so"),("qjs","libqjs.so")):
            executable=prefix/"bin"/local
            assert executable.is_file()
            shutil.copyfile(executable,out/filename)
        site=prefix/"lib/python3.12/site-packages"
        assert (site/"Cryptodome").is_dir()
        shutil.copytree(mut/"mutagen",site/"mutagen",dirs_exist_ok=False)
        folders=["lib","etc"]
        zip_name="libpython.zip.so"
    else:
        for local,filename in (("ffmpeg","libffmpeg.so"),("ffprobe","libffprobe.so")):
            executable=prefix/"bin"/local
            assert executable.is_file()
            shutil.copyfile(executable,out/filename)
        folders=["lib"]
        zip_name="libffmpeg.zip.so"
    # Preserve the wrapper's usr/lib, usr/etc structure and Unix symlink metadata.
    # A stable timestamp ensures deterministic packaging for the same built file bytes.
    stamp=(2025,9,27,0,0,0)
    with zipfile.ZipFile(out/zip_name,"w",compression=zipfile.ZIP_DEFLATED,compresslevel=9) as z:
        items=[]
        for folder in folders:
            base=prefix/folder
            assert base.is_dir()
            items.append(base)
            items.extend(base.rglob("*"))
        for path in sorted(items,key=lambda q:q.relative_to(prefix).as_posix()):
            name="usr/"+path.relative_to(prefix).as_posix()
            st=path.lstat()
            if stat.S_ISLNK(st.st_mode):
                zi=zipfile.ZipInfo(name,stamp);zi.create_system=3;zi.external_attr=(stat.S_IFLNK|0o777)<<16
                dest=os.readlink(path)
                # Refuse absolute links or links escaping this staged runtime.
                if os.path.isabs(dest) or not (path.parent/dest).resolve().is_relative_to(prefix.resolve()):
                    raise SystemExit("Unsafe runtime symlink "+name+" -> "+dest)
                z.writestr(zi,dest.encode())
            elif stat.S_ISDIR(st.st_mode):
                zi=zipfile.ZipInfo(name+"/",stamp);zi.create_system=3;zi.external_attr=(stat.S_IFDIR|0o755)<<16|0x10;z.writestr(zi,b"")
            elif stat.S_ISREG(st.st_mode):
                zi=zipfile.ZipInfo(name,stamp);zi.create_system=3;zi.external_attr=(stat.S_IFREG|stat.S_IMODE(st.st_mode))<<16
                zi.compress_type=zipfile.ZIP_DEFLATED
                with path.open("rb") as i,z.open(zi,"w") as o:shutil.copyfileobj(i,o)
            else:raise SystemExit("Unexpected runtime file type "+name)
# Keep bytes and manifests for later comparison. No replacement of published AARs.
for filename in ("libffmpeg.so","libffprobe.so","libffmpeg.zip.so","libpython.so","libqjs.so","libpython.zip.so"):
    file=out/filename
    with file.open("rb") as f:digest=hashlib.file_digest(f,"sha256").hexdigest()
    print(digest,filename,file.stat().st_size)
print("Candidate staging only. Verify native DT_NEEDED closure, ABI, 16K alignment and actual progressive/DASH/share tests before using it.")

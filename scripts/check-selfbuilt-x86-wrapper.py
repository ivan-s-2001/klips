#!/usr/bin/env python3
"""x86_64 variant guard. Original upstream source pins unchanged; layout from verified x86 stage."""
from pathlib import Path
import argparse,hashlib,json,re,stat,zipfile
root=Path(__file__).resolve().parents[1]
exact={
  "app/src/main/java/com/yausername/youtubedl_android/YoutubeDLRequest.kt": "dc81355719998903f264b672a7af3772f6bddb4a",
  "app/src/main/java/com/yausername/youtubedl_android/YoutubeDLOptions.kt": "c0ec28b264027bdf2554562fa4d0681b370b42a0",
  "app/src/main/java/com/yausername/youtubedl_android/YoutubeDLResponse.kt": "49fd8ddc0701ba085e8711d2a0a53591f6a299ba",
  "app/src/main/java/com/yausername/youtubedl_android/YoutubeDLException.kt": "ef44945b685703501358eb529ab93891c92c89ba",
  "app/src/main/java/com/yausername/youtubedl_android/StreamProcessExtractor.kt": "635510bc2f52d729b607b493842662953b70ff1b",
  "app/src/main/java/com/yausername/youtubedl_android/StreamGobbler.kt": "34f1784e73c7f1937010ba437eaf761883eab5bf",
  "licenses/selfbuilt-wrapper-original/YoutubeDL.kt.txt": "d9ba6c380496c1f023f8fd08e5fe1934fb679d4e",
  "licenses/selfbuilt-wrapper-original/LICENSE": "f288702d2fa16d3cdf0035b15a9fcbc552cd88e7"
}
modified={
  "app/src/main/java/com/yausername/youtubedl_android/YoutubeDL.kt": "f577c742bbbaf97ec1a9ce907f992a8d8e0c9233ed4a69aa2ce065760152c44f",
  "app/src/main/java/com/yausername/youtubedl_android/RuntimeArchive.kt": "86bee7b352dcb8dac5d3e41f8b2900b9514c037f9613eae16504c2445e15faaf",
}

def sha(path):
    with path.open("rb") as f:return hashlib.file_digest(f,"sha256").hexdigest()

def validate_layout(staging, layout_path, report_sha, expected_hashes, expected_elf_count=148, expected_alias_count=52):
    report_path=staging/"RUNTIME-REVIEW.json"
    assert sha(report_path)==report_sha,"stage report SHA"
    report=json.loads(report_path.read_text())
    assert report["status"]=="x86_64-native-staging-only" and report["elfCount"]==expected_elf_count
    assert report["missing"]=={} and report["publicReleaseAllowed"] is False
    assert set(report["jni"])==set(expected_hashes)
    native=staging/"jni"/"x86_64"
    assert {p.name for p in native.iterdir()}==set(expected_hashes)
    assert {p.name for p in (staging/"jni").iterdir()}=={"x86_64"}
    layout=json.loads(layout_path.read_text())
    assert set(layout)=={"libpython.zip.so","libffmpeg.zip.so","executables"}
    executables={}
    alias_count=0
    for name,digest in expected_hashes.items():
        p=native/name
        assert report["jni"][name]["sha256"]==digest==sha(p),name
        assert report["jni"][name]["size"]==p.stat().st_size
        if not name.endswith(".zip.so"):
            executables[name]=digest
            continue
        description=layout[name]
        assert description["sha256"]==digest and set(description)=={"sha256","aliases"}
        with zipfile.ZipFile(p) as z:
            assert z.testzip() is None
            names=set(z.namelist());aliases={}
            for e in z.infolist():
                if stat.S_ISLNK(e.external_attr>>16):
                    target=z.read(e).decode()
                    source=Path(e.filename)
                    assert e.filename.startswith("usr/") and ".." not in source.parts
                    assert 0<len(target)<=255 and "/" not in target and target not in (".","..")
                    assert str(source.parent/target) in names
                    aliases[e.filename]=target
            assert description["aliases"]==aliases,name+" layout aliases"
            alias_count+=len(aliases)
    assert layout["executables"]==executables and alias_count==expected_alias_count
    return alias_count

EXPECTED_HASHES = {
  "libffmpeg.so": "b916dd389d6e8a47153a4af98466c9e9ceabc02d363be737ee40c982634fae4c",
  "libffmpeg.zip.so": "b38b653b691546573a25f1b1621a4cc94d7cd8fbc4f157d4f151954f02780123",
  "libffprobe.so": "dba4379f8fdfbd72529148848f5922c68f67107cf12bb7562364704378dfb777",
  "libpython.so": "894dd7e4f8dcc47dd8e87b5d2696e0e6eb03d125683e8b81475682fb8f619e87",
  "libpython.zip.so": "8b555f0a918e157d77c6e0e1a2d9f3b84bcd2138688d72b8485d32135b37bb6e",
  "libqjs.so": "d295c3d13f5cbd17ac8de1a4e4352ac7099617e3cfa2706977a7c2ac7092b487"
}
EXPECTED_REPORT_SHA = "9d25b856f3d531dd135e5fe6e5bff33b8b6dbbfc59800249ac16d4f20ce903e8"

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--staging",required=True,type=Path)
    args=parser.parse_args()
    for path,expected in exact.items():
        b=(root/path).read_bytes()
        h=hashlib.sha1(b"blob "+str(len(b)).encode()+b"\x00"+b).hexdigest()
        assert h==expected,(path,h)
    for path,expected in modified.items():
        assert hashlib.sha256((root/path).read_bytes()).hexdigest()==expected,path
    g=(root/"app/build.gradle.kts").read_text()
    assert "io.github.junkfood02.youtubedl-android" not in g
    assert "abiFilters += listOf(\"x86_64\")" in g
    assert "applicationIdSuffix = \".x86audit\"" in g
    assert "KLIPS_SELFBUILT_RUNTIME_DIR" in g
    src=(root/"app/src/main/java/com/yausername/youtubedl_android/YoutubeDL.kt").read_text()
    assert "R.raw.ytdlp" not in src and "YoutubeDLUpdater" not in src and "OPENSSL_MODULES" in src and "OPENSSL_CONF" in src
    assert not list((root/"app/src/main").glob("**/ytdlp"))
    for name,digest in EXPECTED_HASHES.items():
        assert f'"{name}" to "{digest}"' in g,(name,"Gradle hash")
    count=validate_layout(args.staging,root/"app/src/main/assets/selfbuilt-runtime-layout.json",EXPECTED_REPORT_SHA,EXPECTED_HASHES)
    print("Pinned upstream Git blobs:",len(exact),"; reviewed modified sources:",len(modified),"; exact x86 ABI/package/6 files/aliases",count,"; no old Maven AAR or dormant raw zipapp.")

if __name__=="__main__":main()

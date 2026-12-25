#!/usr/bin/env python3
"""Fail closed unless the reviewed source wrapper and layout exactly match."""
from pathlib import Path
import hashlib,json,re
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
  "app/src/main/java/com/yausername/youtubedl_android/YoutubeDL.kt": "090e98fdd65386db39942a45291ccf426d75018e3dd8e190fa468624351a7a28",
  "app/src/main/java/com/yausername/youtubedl_android/RuntimeArchive.kt": "86bee7b352dcb8dac5d3e41f8b2900b9514c037f9613eae16504c2445e15faaf",
  "app/src/main/assets/selfbuilt-runtime-layout.json": "9dbae50f7091999698450a99fd42dd72f402478ff105f1d1f44cd8d988f047c8"
}
for path,expected in exact.items():
    b=(root/path).read_bytes()
    h=hashlib.sha1(b"blob "+str(len(b)).encode()+b"\x00"+b).hexdigest()
    assert h==expected,(path,h)
for path,expected in modified.items():
    assert hashlib.sha256((root/path).read_bytes()).hexdigest()==expected,path
g=(root/"app/build.gradle.kts").read_text()
assert "io.github.junkfood02.youtubedl-android" not in g
assert "abiFilters += listOf(\"arm64-v8a\")" in g
assert "applicationIdSuffix = \".arm64audit\"" in g
assert "KLIPS_SELFBUILT_RUNTIME_DIR" in g
src=(root/"app/src/main/java/com/yausername/youtubedl_android/YoutubeDL.kt").read_text()
assert "R.raw.ytdlp" not in src and "YoutubeDLUpdater" not in src and "OPENSSL_MODULES" in src and "OPENSSL_CONF" in src
assert not list((root/"app/src/main").glob("**/ytdlp"))
print("Pinned upstream wrapper Git blobs verified:",len(exact),"; reviewed modified sources/layout:",len(modified),"; no old Maven AAR or dormant raw zipapp.")

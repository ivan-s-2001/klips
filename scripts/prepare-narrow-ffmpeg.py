#!/usr/bin/env python3
"""Create a deliberately narrower candidate FFmpeg Termux recipe from exact pinned source.
No binary is built or released here. The result requires synthetic and real-device A/V tests.
"""
from pathlib import Path
import re,sys,subprocess
root=Path(sys.argv[1]).resolve()
rev=subprocess.check_output(["git","-C",str(root),"rev-parse","HEAD"],text=True).strip()
if rev!="8ddd9a7fc8e06330545487d81bb7591cb40f1aa6":
    raise SystemExit("Use exact pinned Termux source checkout")
recipe=root/"packages/ffmpeg/build.sh"
text=recipe.read_text()
assert 'TERMUX_PKG_VERSION="7.1.1"' in text
assert '--enable-gnutls ' in text or '--enable-gnutls \\' in text
assert '--disable-libfdk-aac' in text and '--enable-gpl' in text and '--enable-version3' in text
text,n=re.subn(r'^TERMUX_PKG_DEPENDS=.*$', 'TERMUX_PKG_DEPENDS="libandroid-glob, libandroid-stub, libbz2, liblzma, openssl, zlib"',text,count=1,flags=re.M)
assert n==1
# Pinned Termux buildorder.py treats an explicitly empty dependency field as a
# package named "". Omit the optional build dependency line entirely.
build_dependency_lines=[line for line in text.splitlines() if line.startswith('TERMUX_PKG_BUILD_DEPENDS=')]
assert len(build_dependency_lines)==1
text='\n'.join(line for line in text.splitlines() if not line.startswith('TERMUX_PKG_BUILD_DEPENDS='))+'\n'
lines=text.splitlines()
filtered=[]
for line in lines:
    strip=line.strip()
    if strip.startswith("--enable-lib") or strip.startswith(("--enable-lcms2 ","--enable-opencl ","--enable-libv4l2 ")):
        # Remove codec/graphics/network optional external libraries. Keep Android
        # platform and built-in codecs, native demux/mux/protocols and OpenSSL TLS.
        continue
    if strip.startswith("--enable-gnutls"):
        indent=line[:len(line)-len(line.lstrip())]
        filtered.extend([indent+"--disable-autodetect \\",indent+"--enable-openssl \\",indent+"--enable-zlib \\",indent+"--enable-bzlib \\",indent+"--enable-lzma \\"])
        continue
    filtered.append(line)
candidate="\n".join(filtered)+"\n"
assert '--enable-openssl' in candidate and '--disable-autodetect' in candidate
assert '--disable-libfdk-aac' in candidate and '--enable-gpl' in candidate and '--enable-version3' in candidate
assert not re.search(r'^\s*--enable-lib(?:x264|x265|aom|vpx|webp|ass|ssh|bluray|mp3lame|vorbis|opus)',candidate,re.M)
recipe.write_text(candidate)
print("Prepared narrow FFmpeg recipe; review git diff before building. Not a tested configuration.")

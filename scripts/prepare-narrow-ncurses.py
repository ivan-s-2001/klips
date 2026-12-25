#!/usr/bin/env python3
"""Narrow optional terminal data in the exact pinned ncurses source recipe.
The native ncurses library, configure flags, core source snapshot and its
checksum, all other package checksums, and other terminal entries remain
unchanged. Klips is not a terminal emulator; foot-specific terminfo is not
required for Python curses/readline or FFmpeg. This is a new source variant
rather than acceptance of a mismatched archive.
"""
import hashlib
from pathlib import Path
import subprocess
import sys

root=Path(sys.argv[1]).resolve()
assert subprocess.check_output(["git","-C",str(root),"rev-parse","HEAD"],text=True).strip()=="8ddd9a7fc8e06330545487d81bb7591cb40f1aa6"
recipe=root/"packages/ncurses/build.sh"
original=recipe.read_bytes()
assert hashlib.sha256(original).hexdigest()=="fe2c23834f8bc0b6674e3f38af3cc9b47e7e0dcdbfb271c09870f9a5661a28bd"
text=original.decode("utf-8")
lines=text.splitlines()
matches=[i for i,line in enumerate(lines) if 'x11-packages/foot/build.sh' in line]
assert len(matches)==3
for i in reversed(matches):
    assert lines[i].endswith('")')
    assert "x11-packages/alacritty/build.sh" in lines[i-1]
    lines[i-1]+=")"
    del lines[i]
# Only these package-install definitions are foot-specific.
cp=[i for i,line in enumerate(lines) if "/full-terminfo/f/foot{" in line]
assert len(cp)==1
del lines[cp[0]]
start=[i for i,line in enumerate(lines) if "# Upstream instructions for building foot's terminfo" in line]
assert len(start)==1
i=start[0]
assert len(lines[i:i+4])==4
assert "codeberg.org/dnkl/foot/" in lines[i+1]
assert "/foot/foot.info" in lines[i+2]
assert "tic -x -e foot,foot-direct" in lines[i+3]
del lines[i:i+4]
candidate="\n".join(lines)+"\n"
assert "x11-packages/foot/build.sh" not in candidate
assert "foot.info" not in candidate
assert 'ncurses-snapshots/archive/${_SNAPSHOT_COMMIT}.tar.gz' in candidate
assert "ec6122c3b8ab930d1477a1dbfd90299e9f715555a98b6e6805d5ae1b0d72becd" in candidate
assert "--enable-widec" in candidate and "--with-shared" in candidate
# Build controls and unrelated archive integrity checks remain intact.
subprocess.run(["bash","-n"],input=candidate,text=True,check=True)
recipe.write_text(candidate)
print("Pinned ncurses recipe narrowed: foot terminfo only omitted.",
      hashlib.sha256(candidate.encode()).hexdigest())

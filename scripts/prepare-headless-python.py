#!/usr/bin/env python3
"""Build a headless ARM64 CPython matching Klips's actual runtime.
Pinned upstream Python core, libraries, archive checksums, and curses/readline,
SSL, SQLite, compression, cryptographic and other required module checks stay.
Only the optional Tk/X11 desktop GUI extension and GUI packaging are excluded.
The unrelated fetchmail GUI subpackage is excluded from this disposable ARM64
recipe view because Termux's global dependency parser requires its Tk subpackage.
"""
from pathlib import Path
import hashlib, subprocess, sys
root=Path(sys.argv[1]).resolve()
assert subprocess.check_output(["git","-C",str(root),"rev-parse","HEAD"],text=True).strip()=="8ddd9a7fc8e06330545487d81bb7591cb40f1aa6"

def read_exact(relative,sha):
    path=root/relative
    raw=path.read_bytes()
    assert hashlib.sha256(raw).hexdigest()==sha,relative
    return path,raw.decode()

p,text=read_exact("packages/python/build.sh","6ce511572bdeb84a16abc2bcc470d2ff0f0a2ce4e6eb03590b50462ab030da6c")
def replace_once(a,b):
    global text
    assert text.count(a)==1,a
    text=text.replace(a,b)
replace_once('TERMUX_PKG_BUILD_DEPENDS="tk"\n','')
replace_once('TERMUX_PKG_SUGGESTS="python-tkinter"\n','')
replace_once('TERMUX_PKG_EXTRA_CONFIGURE_ARGS="ac_cv_file__dev_ptmx=yes ac_cv_file__dev_ptc=no ac_cv_func_wcsftime=no"','TERMUX_PKG_EXTRA_CONFIGURE_ARGS="ac_cv_file__dev_ptmx=yes ac_cv_file__dev_ptc=no ac_cv_func_wcsftime=no py_cv_module__tkinter=n/a"')
replace_once('TERMUX_PKG_RM_AFTER_INSTALL="\n','TERMUX_PKG_RM_AFTER_INSTALL="\nbin/idle*\nlib/python${_MAJOR_VERSION}/idlelib\nlib/python${_MAJOR_VERSION}/tkinter\nlib/python${_MAJOR_VERSION}/turtle.py\nlib/python${_MAJOR_VERSION}/turtledemo\nlib/python${_MAJOR_VERSION}/__pycache__/turtle.*.pyc\n')
replace_once('for module in _bz2 _curses _lzma _sqlite3 _ssl _tkinter zlib; do','for module in _bz2 _curses _lzma _sqlite3 _ssl zlib; do')
replace_once('termux_step_post_massage() {\n','termux_step_post_massage() {\n\tif compgen -G "$TERMUX_PREFIX/lib/python${_MAJOR_VERSION}/lib-dynload/_tkinter.*.so" >/dev/null; then\n\t\ttermux_error_exit "Unexpected Tk GUI module in Klips headless runtime"\n\tfi\n')
assert 'c30bb24b7f1e9a19b11b55a546434f74e739bb4c271a3e3a80ff4380d49f7adb' in text
subprocess.run(["bash","-n"],input=text,text=True,check=True)
p.write_text(text)
print(p.relative_to(root),hashlib.sha256(text.encode()).hexdigest())

for relative,sha in [
    ("packages/python/python-tkinter.subpackage.sh","f993701621aa807a73fb8e62ae4660fadc366648d3ec26efc5f5c51b9cac0c8b"),
    ("packages/fetchmail/fetchmailconf.subpackage.sh","a574e17dbe4ada9cbbfbe6ff59f99e23d56fcae8dad247cbd3f847f05fe369bb"),
]:
    p,text=read_exact(relative,sha)
    assert 'TERMUX_SUBPKG_EXCLUDED_ARCHES=' not in text
    text+='\n# Klips source-build view: optional desktop GUI is unavailable on ARM64.\nTERMUX_SUBPKG_EXCLUDED_ARCHES="aarch64"\n'
    subprocess.run(["bash","-n"],input=text,text=True,check=True)
    p.write_text(text)
    print(p.relative_to(root),hashlib.sha256(text.encode()).hexdigest())

#!/usr/bin/env bash
# Focused ARM64 headless CPython/Cryptodome source build; no APK distribution.
set -euo pipefail
termux="$(realpath "${1:?pass pinned Termux checkout}")"
out="$(realpath -m "${2:?pass new output directory}")"
[[ "$out" != / && "$out" != "$termux" && "$out" != "$termux/"* && ! -e "$out" ]]
[[ "$(git -C "$termux" rev-parse HEAD)" == 8ddd9a7fc8e06330545487d81bb7591cb40f1aa6 ]]
[[ -z "$(git -C "$termux" status --porcelain)" ]]
[[ "$(uname -m)" == x86_64 ]]
[[ "${KLIPS_BUILDER_ENVIRONMENT_ID:-}" == sha256:670ab362bcc1d35872370544e2df3d413fb227c9ac15bbb28caa88eb65938dd8 ]]
grep -Fx 'Pkg.Revision = 28.2.13676358' "$NDK/source.properties"
/usr/bin/python3.12 -c 'import sys, ssl, ctypes, zlib; assert sys.version_info[:2] == (3,12); print(sys.version)'
mkdir -p "$out/debs"
export SOURCE_DATE_EPOCH="$(git -C "$termux" show -s --format=%ct HEAD)"
export TERMUX_NDK_VERSION_NUM=28 TERMUX_NDK_REVISION=c
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
python3 "$ROOT/scripts/prepare-narrow-ncurses.py" "$termux"
python3 "$ROOT/scripts/prepare-headless-python.py" "$termux"
git -C "$termux" diff --binary > "$out/termux-recipe.patch"
git -C "$termux" rev-parse HEAD > "$out/termux-commit.txt"
printf '%s\n' "$KLIPS_BUILDER_ENVIRONMENT_ID" > "$out/builder-image-digest.txt"
cp "$NDK/source.properties" "$out/ndk-source.properties"
/usr/bin/python3.12 --version > "$out/host-python-version.txt"
# Explicitly export path for recursive builds; -o alone only applies to direct targets.
export TERMUX_OUTPUT_DIR="$out/debs"
(
  cd "$termux"
  ./build-package.sh -a aarch64 -F -o "$out/debs" python python-pycryptodomex
) 2>&1 | tee "$out/build.log"
# The caller preserves result and dependency output (including partial builds)
# privately. This final test validates actual successful target packages.
python3 - "$out/debs" <<'PY'
from pathlib import Path
import subprocess,sys,re
pkgs={}
for p in Path(sys.argv[1]).glob("*.deb"):
    name=subprocess.check_output(["dpkg-deb","-f",str(p),"Package"],text=True).strip()
    if name in pkgs:raise SystemExit(f"Duplicate package: {name}")
    pkgs[name]=p
assert {"python","python-pycryptodomex"}.issubset(pkgs)
contents=subprocess.check_output(["dpkg-deb","--contents",str(pkgs["python"])],text=True)
assert "_tkinter." not in contents and "python3.12/tkinter/" not in contents
for mod in ("_bz2","_curses","_lzma","_sqlite3","_ssl","zlib"):
    assert re.search(r"lib-dynload/"+re.escape(mod)+r"\..*\.so",contents),mod
print("HEADLESS PYTHON + CRYPTODOME PACKAGES 2/2; dependency DEB count",len(pkgs))
print("Required compiled extension modules 6/6; no Tk.")
PY

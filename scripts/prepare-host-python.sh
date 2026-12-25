#!/usr/bin/env bash
# Host-only build dependency for Termux CPython cross-build. Never packaged.
set -euo pipefail
version=3.12.11
source_sha=c30bb24b7f1e9a19b11b55a546434f74e739bb4c271a3e3a80ff4380d49f7adb
check_host() {
  test -x /usr/bin/python3.12
  /usr/bin/python3.12 -c 'import sys, ssl, zlib, ctypes, bz2, lzma, sqlite3, venv, ensurepip; assert sys.version_info[:2] == (3,12); print(sys.version); print(ssl.OPENSSL_VERSION)'
}
if check_host; then
  echo "Existing host Python 3.12 passes required standard library imports."
else
  if [[ -e /usr/bin/python3.12 || -L /usr/bin/python3.12 ]]; then
    echo "Existing /usr/bin/python3.12 does not satisfy host requirements; refusing overwrite." >&2
    exit 1
  fi
  work="$(mktemp -d "$HOME/klips-host-python.XXXXXX")"
  prefix="$HOME/klips-host-python-$version"
  [[ ! -e "$prefix" ]]
  cd "$work"
  curl --fail --location --retry 2 --max-time 180 "https://www.python.org/ftp/python/$version/Python-$version.tar.xz" -o python.tar.xz
  printf '%s  %s\n' "$source_sha" python.tar.xz | sha256sum -c -
  tar -xJf python.tar.xz
  cd "Python-$version"
  ./configure --prefix="$prefix" --with-ensurepip=install
  make -j"$(nproc)"
  make altinstall
  "$prefix/bin/python3.12" -c 'import ssl, zlib, ctypes, bz2, lzma, sqlite3, venv, ensurepip; print("HOST SOURCE PYTHON OK")'
  sudo ln -s "$prefix/bin/python3.12" /usr/bin/python3.12
  check_host
fi
command -v python3.12
python3.12 -c 'import sys; assert sys.version_info[:2] == (3,12); print(sys.executable)'
venv="$(mktemp -d "$HOME/klips-host-venv.XXXXXX")"
/usr/bin/python3.12 -m venv "$venv"
"$venv/bin/python" -c 'import ssl, sys; assert sys.version_info[:2] == (3,12); print("HOST VENV OK")'
rm -rf -- "$venv"

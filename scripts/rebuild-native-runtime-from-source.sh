#!/usr/bin/env bash
# Run in a disposable, trusted Linux VM or container from a reviewed pinned image.
# This intentionally does NOT publish, sign, install, or substitute a Maven AAR.
set -euo pipefail
mode="${1:?pass full or narrow}"
abi="${2:?pass aarch64, arm or x86_64}"
termux="${3:?pass a clean pinned Termux checkout}"
out="${4:?pass a new output directory outside Termux checkout}"
case "$mode" in full|narrow) ;; *) echo "Use full or narrow" >&2; exit 1;; esac
case "$abi" in aarch64|arm|x86_64) ;; *) exit 1;; esac
termux="$(realpath "$termux")"; out="$(realpath -m "$out")"
[[ "$out" != / && "$out" != "$termux" && "$out" != "$termux/"* ]]
[[ ! -e "$out" ]] || { echo "Use a fresh output directory"; exit 1; }
rev="$(git -C "$termux" rev-parse HEAD)"
[[ "$rev" == "8ddd9a7fc8e06330545487d81bb7591cb40f1aa6" ]]
[[ -z "$(git -C "$termux" status --porcelain)" ]]
[[ "$(uname -m)" == x86_64 ]]
[[ -n "${NDK:-}" && -f "$NDK/source.properties" ]]
grep -F 'Pkg.Revision = 28.2.13676358' "$NDK/source.properties"
# A build-environment ID is mandatory for evidence. It is not a signing secret.
[[ "${KLIPS_BUILDER_ENVIRONMENT_ID:-}" =~ ^sha256:[a-f0-9]{64}$ ]] || {
  echo "Set KLIPS_BUILDER_ENVIRONMENT_ID to the inspected trusted builder image digest" >&2; exit 1;
}
mkdir "$out"
mkdir "$out/debs"
export SOURCE_DATE_EPOCH="$(git -C "$termux" show -s --format=%ct HEAD)"
export TERMUX_NDK_VERSION_NUM=28 TERMUX_NDK_REVISION=c
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# Narrow mode changes ONLY the disposable checkout and records exact patch.
if [[ "$mode" == narrow ]]; then
  python3 "$ROOT/scripts/prepare-narrow-ffmpeg.py" "$termux"
  python3 "$ROOT/scripts/prepare-narrow-ncurses.py" "$termux"
fi
git -C "$termux" diff --binary > "$out/termux-recipe.patch"
git -C "$termux" rev-parse HEAD > "$out/termux-commit.txt"
printf '%s\n' "$KLIPS_BUILDER_ENVIRONMENT_ID" > "$out/builder-image-digest.txt"
cp "$NDK/source.properties" "$out/ndk-source.properties"
printf '%s\n' "$mode" > "$out/build-mode"
# No -i/-I: dependency binaries are not downloaded instead of building. -F
# builds dependencies from recipes. A standard NDK runtime is copied by the
# pinned libc++ recipe; its authoritative source+exceptions must be retained.
(
  cd "$termux"
  ./build-package.sh -a "$abi" -F -o "$out/debs" quickjs ffmpeg ca-certificates python python-pycryptodomex
) 2>&1 | tee "$out/build.log"
find "$out/debs" -maxdepth 1 -type f -name '*.deb' -print0 | sort -z | xargs -0 sha256sum > "$out/debs-SHA256SUMS"
[[ -s "$out/debs-SHA256SUMS" ]]
# Do not package mixed/unfinished outputs: record every actual dependency,
# license and source change before making the wrapper archives.
find "$out/debs" -maxdepth 1 -type f -name '*.deb' -print0 | while IFS= read -r -d '' pkg; do
  dpkg-deb -f "$pkg" Package Version Architecture Depends || exit 1
done > "$out/package-inventory.txt"
echo "Source build complete ONLY if all commands passed; review dependency closure, packaging and A/V tests before release."

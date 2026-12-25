#!/usr/bin/env bash
# Builds only the audited BSD-licensed WebP 1.6.0 libraries for 64-bit Android.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
work="$(realpath -m "${1:?pass an isolated working directory}")"
original="$(realpath "${2:?pass exact upstream FFmpeg AAR}")"
[[ "$work" != / && "$work" != "$ROOT" ]] || exit 1
# Work only in a dedicated subdirectory, never over an existing user's source tree.
mkdir -p "$work"
marker="$work/.klips-webp16k-work"
if [[ ! -e "$marker" ]]; then
  [[ -z "$(ls -A "$work")" ]] || { echo "Use a fresh dedicated work directory"; exit 1; }
  touch "$marker"
fi
cd "$work"
download() {
  local url="$1" file="$2" digest="$3"
  if [[ ! -f "$file" ]]; then
    curl -fsSL --proto '=https' --proto-redir '=https' --retry 2 --max-time 300 "$url" -o "$file.tmp"
    mv "$file.tmp" "$file"
  fi
  printf '%s  %s\n' "$digest" "$file" | sha256sum -c
}
download https://dl.google.com/android/repository/android-ndk-r28c-linux.zip ndk-r28c.zip dfb20d396df28ca02a8c708314b814a4d961dc9074f9a161932746f815aa552f
printf '%s  %s\n' a7b54a5de87fecd125a17d54f73c446199e72a64 ndk-r28c.zip | sha1sum -c
download https://github.com/Kitware/CMake/releases/download/v3.31.6/cmake-3.31.6-linux-x86_64.tar.gz cmake.tar.gz 5a1133ff103c71eb5120e2cc3de922733e7d8a26a98ae716397e8676adb367bf
download https://github.com/webmproject/libwebp/archive/v1.6.0.tar.gz libwebp-1.6.0.tar.gz 93a852c2b3efafee3723efd4636de855b46f9fe1efddd607e1f42f60fc8f2136
printf '%s  %s\n' 0a87ffa6cf912b0fe76c1a99b9107f543ee2f247935fae2c71f0822eb7bc5f49 "$original" | sha256sum -c
if [[ ! -d android-ndk-r28c ]]; then unzip -q ndk-r28c.zip; fi
if [[ ! -d cmake-3.31.6-linux-x86_64 ]]; then tar xf cmake.tar.gz; fi
grep -F 'Pkg.Revision = 28.2.13676358' android-ndk-r28c/source.properties
rm -rf libwebp-1.6.0 build-arm64-v8a build-x86_64 libs
tar xf libwebp-1.6.0.tar.gz
for entry in 'disable-check-cpufeatures.patch:7a7f441171dd52d574b60d4d12695a1c64b088a3' 'libwebp-1.3.1-pkgconfig-files.patch:99912a70dc0d94248c1a2c7740d5b81e6cc46477'; do
  name="${entry%%:*}"; sha="${entry#*:}"
  patchFile="$ROOT/native/webp16k/$name"
  [[ "$(git hash-object "$patchFile")" == "$sha" ]]
  patch --batch -d libwebp-1.6.0 -p1 < "$patchFile"
done
cmake="$work/cmake-3.31.6-linux-x86_64/bin/cmake"
ndk="$work/android-ndk-r28c"
export SOURCE_DATE_EPOCH=1751932800
for abi in arm64-v8a x86_64; do
  "$cmake" -S libwebp-1.6.0 -B "build-$abi" -G 'Unix Makefiles' \
   -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-24 \
   -DCMAKE_BUILD_TYPE=Release -DCMAKE_SHARED_LINKER_FLAGS='-Wl,--no-undefined,-z,max-page-size=16384' \
   "-DCMAKE_C_FLAGS=-ffile-prefix-map=$work=/usr/src/klips-webp -fdebug-prefix-map=$work=/usr/src/klips-webp" \
   -DBUILD_SHARED_LIBS=ON -DWEBP_ENABLE_SWAP_16BIT_CSP=ON -DWEBP_BUILD_LIBWEBPMUX=ON \
   -DWEBP_BUILD_ANIM_UTILS=OFF -DWEBP_BUILD_CWEBP=OFF -DWEBP_BUILD_DWEBP=OFF \
   -DWEBP_BUILD_GIF2WEBP=OFF -DWEBP_BUILD_IMG2WEBP=OFF -DWEBP_BUILD_VWEBP=OFF \
   -DWEBP_BUILD_WEBPINFO=OFF -DWEBP_BUILD_WEBPMUX=OFF -DWEBP_BUILD_EXTRAS=OFF \
   > "configure-$abi.log" 2>&1 || { tail -100 "configure-$abi.log"; exit 1; }
  "$cmake" --build "build-$abi" --target sharpyuv webpdecoder webp webpdemux libwebpmux --parallel 4 > "build-$abi.log" 2>&1 || { tail -100 "build-$abi.log"; exit 1; }
  mkdir -p "libs/$abi"
  for name in libsharpyuv.so libwebp.so libwebpdecoder.so libwebpdemux.so libwebpmux.so; do
    cp "build-$abi/$name" "libs/$abi/$name"
    "$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded "libs/$abi/$name"
  done
done
mkdir -p out
python3 "$ROOT/scripts/repack-ffmpeg-16k.py" --original "$original" --derived "$work/out/ffmpeg-0.18.1-webp16k.aar" --libs "$work/libs" --manifest "$work/out/webp16k-report.json"
cp libwebp-1.6.0.tar.gz out/
cp "$ROOT/native/webp16k/"* out/
sha256sum out/ffmpeg-0.18.1-webp16k.aar

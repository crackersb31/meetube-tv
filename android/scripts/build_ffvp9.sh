#!/usr/bin/env bash
set -euo pipefail

# Builds a minimal static FFmpeg (VP9 decoder only, with ARM NEON/ASM and
# frame/slice pthreads) for Shield HDR builds into android/app/src/main/cpp/prebuilt/<abi>.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ANDROID_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
OUT_ROOT="${ANDROID_DIR}/app/src/main/cpp/prebuilt"
FFMPEG_TAG="${FFMPEG_TAG:-n7.1.1}"
API="${ANDROID_API:-26}"
ABIS="${ABIS:-arm64-v8a armeabi-v7a}"
WORK_DIR="${WORK_DIR:-/tmp/meetube-ffvp9-build}"

find_ndk() {
  for cand in "${ANDROID_NDK_HOME:-}" "${ANDROID_NDK_ROOT:-}" "${ANDROID_NDK:-}"; do
    if [[ -n "$cand" && -d "$cand/toolchains/llvm/prebuilt" ]]; then
      echo "$cand"
      return 0
    fi
  done
  for sdk in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}"; do
    if [[ -n "$sdk" && -d "$sdk/ndk" ]]; then
      local latest
      latest="$(ls -1d "$sdk/ndk/"* 2>/dev/null | sort -V | tail -n 1 || true)"
      if [[ -n "$latest" && -d "$latest/toolchains/llvm/prebuilt" ]]; then
        echo "$latest"
        return 0
      fi
    fi
  done
  echo "ERROR: Android NDK not found. Set ANDROID_NDK_HOME or ANDROID_HOME." >&2
  return 1
}

NDK="$(find_ndk)"
HOST_TAG="$(ls -1 "$NDK/toolchains/llvm/prebuilt" | head -n 1)"
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/$HOST_TAG"
echo "Using NDK: $NDK (toolchain: $HOST_TAG)"

SRC_DIR="${FFMPEG_SRC:-$WORK_DIR/ffmpeg-$FFMPEG_TAG}"
mkdir -p "$WORK_DIR"
if [[ ! -f "$SRC_DIR/configure" ]]; then
  rm -rf "$SRC_DIR"
  git clone --depth 1 --branch "$FFMPEG_TAG" https://github.com/FFmpeg/FFmpeg.git "$SRC_DIR"
fi

JOBS="$(nproc 2>/dev/null || sysctl -n hw.ncpu 2>/dev/null || echo 4)"

build_abi() {
  local abi="$1"
  local arch target extra_cflags extra_cfg=()

  case "$abi" in
    arm64-v8a)
      arch="aarch64"
      target="aarch64-linux-android"
      extra_cflags="-O3 -fPIC"
      ;;
    armeabi-v7a)
      arch="arm"
      target="armv7a-linux-androideabi"
      extra_cflags="-O3 -fPIC -mfpu=neon"
      extra_cfg+=(--cpu=armv7-a)
      ;;
    *)
      echo "Unsupported ABI: $abi" >&2
      return 1
      ;;
  esac

  local cc="$TOOLCHAIN/bin/${target}${API}-clang"
  local cxx="$TOOLCHAIN/bin/${target}${API}-clang++"
  local out_dir="$OUT_ROOT/$abi"
  local build_dir="$WORK_DIR/build-$abi"

  if [[ -f "$out_dir/lib/libavcodec.a" && -f "$out_dir/lib/libavutil.a" && -f "$out_dir/include/libavcodec/avcodec.h" ]]; then
    echo "Prebuilt ffvp9 already present for $abi in $out_dir"
    return 0
  fi

  rm -rf "$build_dir" "$out_dir"
  mkdir -p "$build_dir" "$out_dir"

  echo "=== Configuring ffvp9 for $abi (API $API) ==="
  (
    cd "$build_dir"
    "$SRC_DIR/configure" \
      --prefix="$out_dir" \
      --enable-cross-compile \
      --target-os=android \
      --arch="$arch" \
      "${extra_cfg[@]}" \
      --cc="$cc" \
      --cxx="$cxx" \
      --as="$cc" \
      --ld="$cc" \
      --ar="$TOOLCHAIN/bin/llvm-ar" \
      --nm="$TOOLCHAIN/bin/llvm-nm" \
      --ranlib="$TOOLCHAIN/bin/llvm-ranlib" \
      --strip="$TOOLCHAIN/bin/llvm-strip" \
      --sysroot="$TOOLCHAIN/sysroot" \
      --extra-cflags="$extra_cflags" \
      --enable-static \
      --disable-shared \
      --enable-pic \
      --enable-pthreads \
      --enable-asm \
      --enable-neon \
      --disable-debug \
      --disable-stripping \
      --disable-programs \
      --disable-doc \
      --disable-avdevice \
      --disable-avformat \
      --disable-swscale \
      --disable-swresample \
      --disable-avfilter \
      --disable-postproc \
      --disable-network \
      --disable-vulkan \
      --disable-iconv \
      --disable-zlib \
      --disable-bzlib \
      --disable-lzma \
      --disable-xlib \
      --disable-everything \
      --enable-decoder=vp9 \
      --enable-bsf=vp9_superframe_split

    make -j"$JOBS"
    make install
  )

  rm -rf "$out_dir/share" "$out_dir/lib/pkgconfig"
  echo "=== Built ffvp9 for $abi ==="
  ls -lh "$out_dir/lib/libavcodec.a" "$out_dir/lib/libavutil.a"
}

for abi in $ABIS; do
  build_abi "$abi"
done

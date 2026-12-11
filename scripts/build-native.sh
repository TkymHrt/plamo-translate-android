#!/usr/bin/env bash
# Windows Git Bash. Build the CPU-only JNI library for POCO X7 Pro.
set -euo pipefail
cd "$(dirname "$0")/.."
root=$(pwd -W)
cache=$(cygpath -am "${RODIN_CACHE_DIR:-.cache}")
ndk=$(cygpath -am "${ANDROID_NDK_ROOT:-$cache/android-ndk-r29}")
source=$(cygpath -am "${LLAMA_SOURCE:-$cache/llama.cpp-b13171}")
cmake="$cache/cmake-3.31.12-windows-x86_64/bin/cmake.exe"
build=$(cygpath -am "${RODIN_NATIVE_BUILD_DIR:-build/native}")
export MSYS2_ARG_CONV_EXCL='*'
args=()
if [[ -n ${KLEIDIAI_SOURCE:-} ]]; then
  args+=("-DFETCHCONTENT_SOURCE_DIR_KLEIDIAI=$(cygpath -am "$KLEIDIAI_SOURCE")")
fi
"$cmake" -S "$root/native" -B "$build" -G Ninja \
  "-DCMAKE_MAKE_PROGRAM=$cache/ninja.exe" -DCMAKE_BUILD_TYPE=Release \
  "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-31 -DANDROID_STL=c++_static \
  "-DLLAMA_SOURCE=$source" "${args[@]}"
"$cmake" --build "$build" --target rodinmt --parallel "${JOBS:-6}"
"$ndk/toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-strip.exe" \
  -o "$build/librodinmt-stripped.so" "$build/librodinmt.so"

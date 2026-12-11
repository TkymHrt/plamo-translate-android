#!/usr/bin/env bash
# Windows Git Bash; requires curl, unzip and tar.
# Includes ~1 GB of toolchain downloads, but no model weights.
set -euo pipefail
cd "$(dirname "$0")/.."
cache=${RODIN_CACHE_DIR:-.cache}
cache=$(cygpath -am "$cache")
mkdir -p "$cache/sdk"
verify() {
  local file=$1 digest=$2
  if [[ ${#digest} == 40 ]]; then printf '%s *%s\n' "$digest" "$file" | sha1sum -c -
  else printf '%s *%s\n' "$digest" "$file" | sha256sum -c -; fi
}
archive() {
  local name=$1 url=$2 hash=$3 dest=$4 sentinel=$5
  [[ -e "$sentinel" ]] && return 0
  local file="$cache/$name"
  if [[ ! -f "$file" ]] || ! verify "$file" "$hash" >/dev/null; then
    curl --fail --location --retry 2 --silent --show-error "$url" -o "$file.part"
    verify "$file.part" "$hash"
    mv "$file.part" "$file"
  fi
  case "$file" in
    *.zip) unzip -qo "$file" -d "$dest" ;;
    *.tgz) tar xzf "$file" -C "$dest" ;;
  esac
  [[ -e "$sentinel" ]]
}
archive platform.zip https://dl.google.com/android/repository/platform-36_r02.zip \
  2c1a80dd4d9f7d0e6dd336ec603d9b5c55a6f576 "$cache/sdk" "$cache/sdk/android-36/android.jar" & p1=$!
archive build-tools.zip https://dl.google.com/android/repository/build-tools_r36_windows.zip \
  f16ccffd34de8790dede813a6c7d8e2c11a27b50 "$cache/sdk" "$cache/sdk/android-16/aapt2.exe" & p2=$!
archive ndk.zip https://dl.google.com/android/repository/android-ndk-r29-windows.zip \
  ab3bb30fbb9e6903666d60c55d11e78b04e07472 "$cache" "$cache/android-ndk-r29/toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-strip.exe" & p3=$!
archive cmake.zip https://github.com/Kitware/CMake/releases/download/v3.31.12/cmake-3.31.12-windows-x86_64.zip \
  0c4baa40f28b3f8225eb3fdf6946c987b4fe901403b4eaf2fbbd9378100aaa0c "$cache" "$cache/cmake-3.31.12-windows-x86_64/bin/cmake.exe" & p4=$!
archive ninja.zip https://github.com/ninja-build/ninja/releases/download/v1.13.2/ninja-win.zip \
  07fc8261b42b20e71d1720b39068c2e14ffcee6396b76fb7a795fb460b78dc65 "$cache" "$cache/ninja.exe" & p5=$!
archive llama-source.tgz https://codeload.github.com/ggml-org/llama.cpp/tar.gz/refs/tags/b13171 \
  87436fb8d5c089eb4949cb6cc5374108dfb30617b9f57cf4f886295cc4133499 "$cache" "$cache/llama.cpp-b13171/include/llama.h" & p6=$!
status=0
for job in "$p1" "$p2" "$p3" "$p4" "$p5" "$p6"; do wait "$job" || status=1; done
exit "$status"

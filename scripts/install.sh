#!/usr/bin/env bash
# Windows Git Bash with ADB in PATH or ADB set to the path of adb.exe.
set -euo pipefail
cd "$(dirname "$0")/.."
ADB=${ADB:-adb}
export MSYS2_ARG_CONV_EXCL='*'
case "${1:-}" in
  '') files=(rodin-mt.apk) ;;
  --with-tests) files=(rodin-mt.apk rodin-mt-test.apk) ;;
  *) echo 'Usage: scripts/install.sh [--with-tests]' >&2; exit 2 ;;
esac
for file in "${files[@]}"; do
  "$ADB" install -r "$(cygpath -am "build/apk/$file")"
done

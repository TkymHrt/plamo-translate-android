#!/usr/bin/env bash
# Run against an installed debug app+test APK (see docs/testing.md).
set -euo pipefail
cd "$(dirname "$0")/.."
mode=${1:?smoke-device.sh ready|service|languages|all|share|settings|long|review|missing|invalid|saf|layout|offline|resume|stream OUT [layout-theme]}
out=${2:?output log required}
ADB=${ADB:-adb}
export MSYS2_ARG_CONV_EXCL='*'
mkdir -p "$(dirname "$out")"
bench=dev.rodin.mt.bench
before="$out.before.txt"
"$ADB" shell 'date; getprop ro.build.fingerprint; wm size; wm density; settings get system font_scale; settings get global airplane_mode_on; cmd uimode night; dumpsys window | grep isKeyguardShowing' >"$before"
ui() { "$ADB" shell am instrument -w -r "$@" "$bench/.UiSmoke"; }
case "$mode" in
  service) "$ADB" shell am instrument -w -r "$bench/.ServiceSmoke" >"$out" ;;
  ready|languages|all|share|settings|long|invalid|saf|resume|stream) ui -e mode "$mode" >"$out" ;;
  review|missing) ui -e mode "$mode" -e capture yes >"$out" ;;
  layout)
    theme=${3:?yes for dark / no for light}
    [[ "$theme" = yes || "$theme" = no ]]
    # The instrumentation overrides only this Activity's resources, not global settings.
    [[ "${4:-2.0}" =~ ^[12](\.[0-9]+)?$ ]]
    ui -e mode layout -e theme "$theme" -e font_scale "${4:-2.0}" >"$out"
    ;;
  offline)
    old_airplane=$("$ADB" shell settings get global airplane_mode_on | tr -d '\r')
    [[ "$old_airplane" =~ ^[01]$ ]]
    wifi_status=$("$ADB" shell cmd wifi status)
    case "$wifi_status" in
      *'Wifi is enabled'*) old_wifi=enable ;;
      *'Wifi is disabled'*) old_wifi=disable ;;
      *) printf 'Unknown Wi-Fi state: %s\n' "$wifi_status" >&2; exit 1 ;;
    esac
    restore_radios() {
      if [[ "$old_airplane" = 0 ]]; then "$ADB" shell cmd connectivity airplane-mode disable; else "$ADB" shell cmd connectivity airplane-mode enable; fi
      "$ADB" shell svc wifi "$old_wifi"
    }
    trap restore_radios EXIT
    "$ADB" shell cmd connectivity airplane-mode enable
    "$ADB" shell svc wifi disable
    for _ in {1..10}; do
      if "$ADB" shell dumpsys connectivity | grep 'Active default network:' | grep -qiE '(none|null)'; then break; fi
      sleep 1
    done
    { "$ADB" shell 'settings get global airplane_mode_on; cmd wifi status'; "$ADB" shell dumpsys connectivity | grep 'Active default network:'; } >"$out.radio.txt"
    tr -d '\r' <"$out.radio.txt" | grep -qx '1'
    grep -qiF 'Wifi is disabled' "$out.radio.txt"
    grep -qiE 'Active default network: (none|null)' "$out.radio.txt"
    ui -e mode ready -e paste no >"$out"
    ;;
  *) echo "Unknown mode: $mode" >&2; exit 2 ;;
esac

grep -q '^INSTRUMENTATION_RESULT: pass=PASS' "$out"

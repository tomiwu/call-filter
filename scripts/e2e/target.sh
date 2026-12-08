#!/bin/bash
# Sourced by the E2E scripts. Pins adb to one emulator and refuses any real device.
# ANDROID_SERIAL (if set) must start with "emulator-". If unset, exactly one emulator must be online.
_adb="${ADB:-adb}"
if [ -z "${ANDROID_SERIAL:-}" ]; then
  _emus="$("$_adb" devices 2>/dev/null | awk '$2 == "device" && $1 ~ /^emulator-/ { print $1 }')"
  if [ "$(printf '%s\n' "$_emus" | grep -c .)" -ne 1 ]; then
    echo "E2E: need exactly one online emulator or ANDROID_SERIAL=emulator-NNNN; found: ${_emus:-none}" >&2
    exit 2
  fi
  ANDROID_SERIAL="$_emus"
fi
case "$ANDROID_SERIAL" in
  emulator-[0-9]*) ;;
  *) echo "E2E: refusing target '$ANDROID_SERIAL': only emulator-NNNN is allowed, never a real device." >&2; exit 2 ;;
esac
export ANDROID_SERIAL

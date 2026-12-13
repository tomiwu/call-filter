#!/bin/bash
# Cold-boot a headless emulator for the E2E harness (see docs/E2E.md).
# Usage: scripts/e2e/emu-start.sh [AVD_NAME]   (default: callfilter36)
# Then run scripts/e2e/run.sh: it installs the :phone debug APK.
# Needs ANDROID_HOME (default ~/Android/sdk) with emulator, platform-tools, and
# system-images;android-36;default;x86_64. Host audio is off: the app gets the caller audio from the debug PCM seam.
# With QEMU_AUDIO_IN_DRV or QEMU_AUDIO_OUT_DRV set, host audio is not forced off. scripts/e2e/mic/blackhole-run.sh sets them
# (input coreaudio, output none) for the real microphone path (docs/E2E.md).
# Then the emulator gets -allow-host-audio: without it the emulator zeroes the host input (issue #136). The output stays off.
set -u
AVD="${1:-callfilter36}"
ANDROID_SERIAL="${ANDROID_SERIAL:-emulator-5554}"
case "$ANDROID_SERIAL" in emulator-[0-9]*) ;; *) echo "E2E: refusing target '$ANDROID_SERIAL': only emulator-NNNN is allowed." >&2; exit 2 ;; esac
export ANDROID_SERIAL; PORT="${ANDROID_SERIAL#emulator-}"
SDK="${ANDROID_HOME:-$HOME/Android/sdk}"; ADB="$SDK/platform-tools/adb"
OUT="$(cd "$(dirname "$0")" && pwd)/out"; mkdir -p "$OUT"
"$ADB" emu kill >/dev/null 2>&1
for _ in $(seq 1 15); do pgrep -f "qemu-system.*-avd $AVD" >/dev/null || break; sleep 1; done
pkill -9 -f "qemu-system.*-avd $AVD" 2>/dev/null; sleep 1
rm -f "$HOME/.android/avd/$AVD.avd/"*.lock
"$ADB" kill-server >/dev/null 2>&1; "$ADB" start-server >/dev/null 2>&1
[ -n "${QEMU_AUDIO_IN_DRV:-}${QEMU_AUDIO_OUT_DRV:-}" ] || export QEMU_AUDIO_DRV=none
# (The ${A[@]+...} form keeps an empty array safe under set -u in bash 3.2 on macOS.)
# Host audio input only when the mic phase asks for a real input driver (not "none").
HOST_AUDIO=()
case "${QEMU_AUDIO_IN_DRV:-none}" in none) ;; *) HOST_AUDIO=(-allow-host-audio) ;; esac
nohup "$SDK/emulator/emulator" -avd "$AVD" -port "$PORT" -no-window -no-snapshot -no-boot-anim -no-metrics \
  ${HOST_AUDIO[@]+"${HOST_AUDIO[@]}"} -gpu swiftshader_indirect > "$OUT/emulator.log" 2>&1 &
for i in $(seq 1 75); do
  [ "$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && { echo "booted after ~$((i * 4)) s"; exit 0; }
  sleep 4
done
echo "emulator did not boot; see $OUT/emulator.log" >&2; exit 1

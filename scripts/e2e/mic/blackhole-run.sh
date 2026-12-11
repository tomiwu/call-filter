#!/bin/bash
# Run a command while the Mac default INPUT is BlackHole 2ch, so the emulator hears digital silence
# and never a real microphone (see docs/E2E.md).
# Usage: scripts/e2e/mic/blackhole-run.sh [COMMAND [ARGS...]]   (default command: scripts/e2e/run.sh)
# MODE=hold is the only mode: the emulator follows the current default input, so this script sets
# BlackHole as the default input, holds it while the command runs, and restores the old input on exit.
# This script changes the input only. It never changes the output device and plays no sound.
# E2E_MIC=blackhole (issue #107): the real microphone path. The emulator reads the default input when it boots, so this
# script boots the emulator itself, after BlackHole is the input, with QEMU_AUDIO_IN_DRV=coreaudio QEMU_AUDIO_OUT_DRV=none.
# It refuses to run the command when the emulator output is not off. The command is then run.sh (E2E_MIC is passed on).
# Env: ANDROID_SERIAL (emulator-NNNN; default emulator-5554 with E2E_MIC), ADB, CFAUDIO (helper path), BLACKHOLE_NAME,
#   CF_LOCK_DIR, MODE, E2E_MIC, EMU_START (the emulator start script), CF_EMU_ENV_CMD (prints the emulator environment).
# Exit codes: the command's code; 2 refused (set-up or target); 3 another run holds the lock.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
MODE="${MODE:-hold}"
NAME="${BLACKHOLE_NAME:-BlackHole 2ch}"
die() { echo "blackhole-run: $*" >&2; exit "${2:-2}"; }

[ "$MODE" = hold ] || die "MODE=$MODE is not supported. Only MODE=hold exists."
E2E_MIC="${E2E_MIC:-}"
case "$E2E_MIC" in
  ""|blackhole) ;;
  *) die "E2E_MIC=$E2E_MIC is not supported. Use E2E_MIC=blackhole or leave it unset." ;;
esac
# The emulator is not running yet when this script boots it, so the serial cannot be found by a scan.
[ "$E2E_MIC" != blackhole ] || [ -n "${ANDROID_SERIAL:-}" ] || ANDROID_SERIAL=emulator-5554
ADB="${ADB:-adb}"
# Pins one emulator and refuses a real device (exits 2 itself).
# shellcheck source=../target.sh
. "$HERE/../target.sh"

CFAUDIO="${CFAUDIO:-$HERE/.build/cfaudio}"
export CFAUDIO
[ -x "$CFAUDIO" ] || die "cfaudio helper missing: $CFAUDIO. Run scripts/e2e/mic/install-blackhole.sh first."

# One run at a time: the default input is shared by the whole Mac. The lock names the emulator serial.
LOCK="${CF_LOCK_DIR:-${TMPDIR:-/tmp}/callfilter-blackhole.lock}"
read_lock_pid() {
  sed -n 1p "$LOCK/info" 2>/dev/null | tr -d '[:space:]'
}

acquire_lock() {
  if mkdir "$LOCK" 2>/dev/null; then return 0; fi
  local waited=0 pid
  # The owner writes "info" just after mkdir. Poll before you call an empty lock stale.
  while [ "$waited" -lt 10 ]; do
    pid="$(read_lock_pid)"
    if [ -n "$pid" ]; then
      if kill -0 "$pid" 2>/dev/null; then
        die "another run (pid $pid, $(sed -n 2p "$LOCK/info" 2>/dev/null)) holds the lock $LOCK" 3
      fi
      break
    fi
    sleep 0.1
    waited=$((waited + 1))
  done
  rm -rf "$LOCK"
  local tries=0
  while [ "$tries" -lt 10 ]; do
    if mkdir "$LOCK" 2>/dev/null; then return 0; fi
    sleep 0.1
    tries=$((tries + 1))
  done
  die "cannot take the lock $LOCK" 3
}
acquire_lock
printf '%s\n%s\n' "$$" "$ANDROID_SERIAL" > "$LOCK/info"

SAVED=""
CHILD=""
cleanup() {
  trap - EXIT INT TERM HUP
  if [ -n "$CHILD" ] && kill -0 "$CHILD" 2>/dev/null; then kill "$CHILD" 2>/dev/null; wait "$CHILD" 2>/dev/null; fi
  if [ -n "$SAVED" ] && [ "$("$CFAUDIO" get 2>/dev/null)" != "$SAVED" ]; then
    "$CFAUDIO" set "$SAVED" >/dev/null 2>&1 \
      || echo "blackhole-run: WARNING: could not restore the default input '$SAVED'. Set it in System Settings > Sound." >&2
  fi
  rm -rf "$LOCK"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP

HOLE="$("$CFAUDIO" list | awk -F'\t' -v n="$NAME" '$2 == n { print $1; exit }')"
[ -n "$HOLE" ] || die "input device '$NAME' not found. Run scripts/e2e/mic/install-blackhole.sh."
CURRENT="$("$CFAUDIO" get)" || die "cannot read the default input."
[ "$CURRENT" != "$HOLE" ] \
  || die "the default input is already '$NAME' (an earlier run may have stopped). Set your normal input in System Settings > Sound, then run again."

SAVED="$CURRENT"
"$CFAUDIO" set "$HOLE" >/dev/null || die "cannot set '$NAME' as the default input."
# Never run with a real microphone as the input.
[ "$("$CFAUDIO" get)" = "$HOLE" ] || die "the default input is not '$NAME' after the change. Refusing to run."
echo "blackhole-run: default input is '$NAME' for $ANDROID_SERIAL (restores '$SAVED' on exit)"

# The emulator environment: BSD ps prints it after the command line (macOS and Linux). Empty when no emulator runs.
emulator_env() {
  if [ -n "${CF_EMU_ENV_CMD:-}" ]; then "$CF_EMU_ENV_CMD"; return; fi
  local pid; pid="$(pgrep -f "qemu-system.*-avd ${EMU_AVD:-callfilter36}" | head -1)"
  [ -n "$pid" ] && ps eww -p "$pid"
}
# True only when the emulator process has QEMU_AUDIO_OUT_DRV=none. An unknown environment is not "off".
emulator_output_off() {
  emulator_env 2>/dev/null | tr ' ' '\n' | grep -qx 'QEMU_AUDIO_OUT_DRV=none'
}

if [ "$E2E_MIC" = blackhole ]; then
  EMU_START="${EMU_START:-$HERE/../emu-start.sh}"
  QEMU_AUDIO_IN_DRV=coreaudio QEMU_AUDIO_OUT_DRV=none "$EMU_START" ${EMU_AVD:+"$EMU_AVD"} \
    || die "the emulator did not start."
  if ! emulator_output_off; then
    "$ADB" emu kill >/dev/null 2>&1
    die "the audio output of the emulator is not off (QEMU_AUDIO_OUT_DRV=none). Refusing to run: it could play on the speakers."
  fi
  echo "blackhole-run: emulator $ANDROID_SERIAL booted with input coreaudio (BlackHole) and output none"
fi

if [ "$#" -eq 0 ]; then set -- "$HERE/../run.sh"; fi
"$@" &
CHILD=$!
wait "$CHILD"
code=$?
CHILD=""
exit "$code"

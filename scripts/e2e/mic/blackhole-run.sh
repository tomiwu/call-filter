#!/bin/bash
# Run a command while the Mac default INPUT is BlackHole 2ch, so the emulator hears digital silence
# and never a real microphone (see docs/E2E.md).
# Usage: scripts/e2e/mic/blackhole-run.sh [COMMAND [ARGS...]]   (default command: scripts/e2e/run.sh)
# MODE=hold is the only mode: the emulator follows the current default input, so this script sets
# BlackHole as the default input, holds it while the command runs, and restores the old input on exit.
# This script changes the input only. It never changes the output device and plays no sound.
# Env: ANDROID_SERIAL (emulator-NNNN), ADB, CFAUDIO (helper path), BLACKHOLE_NAME, CF_LOCK_DIR, MODE.
# Exit codes: the command's code; 2 refused (set-up or target); 3 another run holds the lock.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
MODE="${MODE:-hold}"
NAME="${BLACKHOLE_NAME:-BlackHole 2ch}"
die() { echo "blackhole-run: $*" >&2; exit "${2:-2}"; }

[ "$MODE" = hold ] || die "MODE=$MODE is not supported. Only MODE=hold exists."
ADB="${ADB:-adb}"
# Pins one emulator and refuses a real device (exits 2 itself).
# shellcheck source=../target.sh
. "$HERE/../target.sh"

CFAUDIO="${CFAUDIO:-$HERE/.build/cfaudio}"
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

if [ "$#" -eq 0 ]; then set -- "$HERE/../run.sh"; fi
"$@" &
CHILD=$!
wait "$CHILD"
code=$?
CHILD=""
exit "$code"

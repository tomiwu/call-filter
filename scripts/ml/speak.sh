#!/usr/bin/env bash
# Speak the lines of a TSV and make them sound like a phone line (issue #61).
#
# Usage: scripts/ml/speak.sh --src FILE.tsv --out DIR [--voices piper|say|all] [--voices-dir DIR] [--seed N] [--limit N] [--force]
#
#   --src         source TSV: category<TAB>text (from gen_lines.py, or hand.tsv)
#   --out         work folder. It gets raw/<voice>/<line>.wav (clean) and phone/<voice>/<line>.wav (phone line).
#   --voices      piper: 3 Polish Piper voices (default on a Linux box). say: macOS `say -v Zosia` at 3 rates.
#                 all: both. "say" needs a Mac. Default: say on macOS, piper elsewhere.
#   --voices-dir  folder with the Piper .onnx files (default .tools/piper-voices)
#   --seed        seed of the random SNR (15-30 dB), gain and noise (default 1)
#
# Needs python3 (or the PYTHON variable) with piper-tts (Piper voices) and ffmpeg (PATH, or the FFMPEG variable).
# The audio is synthetic and git-ignored. Never commit it. Run transcribe.py on <out>/phone next.
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
py="${PYTHON:-python3}"

usage() { sed -n '2,/^set -euo/p' "${BASH_SOURCE[0]}" | sed '$d' | sed 's/^# \{0,1\}//'; }
die() { echo "speak.sh: $*" >&2; exit 2; }

src="" out="" voices="" voices_dir=".tools/piper-voices" seed=1 limit="" force=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    -h | --help) usage; exit 0 ;;
    --src) src="${2:?--src needs a value}"; shift 2 ;;
    --out) out="${2:?--out needs a value}"; shift 2 ;;
    --voices) voices="${2:?--voices needs a value}"; shift 2 ;;
    --voices-dir) voices_dir="${2:?--voices-dir needs a value}"; shift 2 ;;
    --seed) seed="${2:?--seed needs a value}"; shift 2 ;;
    --limit) limit="${2:?--limit needs a value}"; shift 2 ;;
    --force) force="--force"; shift ;;
    *) die "unknown option: $1 (see --help)" ;;
  esac
done

[[ -n "$src" && -n "$out" ]] || die "--src and --out are required (see --help)"
[[ -f "$src" ]] || die "source file not found: $src"
if [[ -z "$voices" ]]; then
  if [[ "$(uname -s)" == "Darwin" ]]; then voices="say"; else voices="piper"; fi
fi
case "$voices" in piper | say | all) ;; *) die "--voices must be piper, say or all" ;; esac

synth_args=(--src "$src" --out "$out/raw")
[[ -n "$limit" ]] && synth_args+=(--limit "$limit")
[[ -n "$force" ]] && synth_args+=("$force")

if [[ "$voices" == "say" || "$voices" == "all" ]]; then
  [[ "$(uname -s)" == "Darwin" ]] || die "the say voices need macOS"
  "$py" "$here/synth.py" --backend say "${synth_args[@]}"
fi
if [[ "$voices" == "piper" || "$voices" == "all" ]]; then
  "$py" "$here/synth.py" --backend piper --voices-dir "$voices_dir" "${synth_args[@]}"
fi

phone_args=(--raw "$out/raw" --out "$out/phone" --seed "$seed")
[[ -n "$force" ]] && phone_args+=("$force")
"$py" "$here/phone_line.py" "${phone_args[@]}"
echo "speak.sh: phone-line clips are in $out/phone"

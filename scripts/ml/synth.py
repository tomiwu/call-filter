#!/usr/bin/env python3
"""Speak the source lines with synthetic voices (issue #61). Writes raw clean WAV files.

Backends:
  piper  the Polish voices pl_PL-gosia-medium, pl_PL-darkman-medium, pl_PL-mc_speech-medium
         (open voices; needs `pip install piper-tts` and the .onnx files, see README)
  say    macOS `say -v Zosia` at three rates (only on a Mac)
Output: <out>/<voice>/<line>.wav, where <line> is the 1-based line number in the source TSV, four digits.
The source TSV is read with gen_lines.load_tsv (a blank line is not counted). All speech is synthetic.
"""

from __future__ import annotations

import argparse
import subprocess
import sys
import wave
from pathlib import Path
from typing import Sequence

import gen_lines

PIPER_VOICES = ("pl_PL-gosia-medium", "pl_PL-darkman-medium", "pl_PL-mc_speech-medium")
SAY_VOICE = "Zosia"
SAY_RATES = (140, 175, 210)  # words per minute: slow, default, fast
SAY_FORMAT = "LEI16@22050"


class SynthError(Exception):
    """A voice is missing or a synthesis step failed."""


def short_name(piper_voice: str) -> str:
    """pl_PL-gosia-medium -> gosia"""
    return piper_voice.split("-", 1)[1].rsplit("-", 1)[0]


def say_name(rate: int) -> str:
    return f"{SAY_VOICE.lower()}-r{rate}"


def clip_name(line: int) -> str:
    return f"{line:04d}.wav"


def say_command(voice: str, rate: int, text: str, target: Path) -> list[str]:
    # "--" stops option parsing, so a text that starts with "-" is still text.
    return ["say", "-v", voice, "-r", str(rate), "-o", str(target), "--file-format=WAVE", f"--data-format={SAY_FORMAT}", "--", text]


def _targets(out: Path, voice: str, count: int, force: bool) -> list[tuple[int, Path]]:
    folder = out / voice
    folder.mkdir(parents=True, exist_ok=True)
    return [(line, folder / clip_name(line)) for line in range(1, count + 1) if force or not (folder / clip_name(line)).exists()]


def run_say(lines: Sequence[tuple[str, str]], out: Path, force: bool) -> None:
    for rate in SAY_RATES:
        for line, target in _targets(out, say_name(rate), len(lines), force):
            result = subprocess.run(say_command(SAY_VOICE, rate, lines[line - 1][1], target), capture_output=True, check=False)
            if result.returncode != 0:
                raise SynthError(f"say failed for line {line}: is the voice {SAY_VOICE} installed?")


def _load_piper(voices_dir: Path, voice: str):  # noqa: ANN202 - the piper type is not imported at module level
    model = voices_dir / f"{voice}.onnx"
    if not model.exists():
        raise SynthError(f"voice file not found: {model}")
    try:
        from piper_tts import PiperVoice  # the name since piper-tts 1.9
    except ImportError:
        try:
            from piper import PiperVoice  # older piper-tts
        except ImportError as error:
            raise SynthError("the piper-tts package is not installed") from error
    return PiperVoice.load(str(model))


def run_piper(lines: Sequence[tuple[str, str]], out: Path, voices_dir: Path, force: bool) -> None:
    for voice in PIPER_VOICES:
        todo = _targets(out, short_name(voice), len(lines), force)
        if not todo:
            continue
        loaded = _load_piper(voices_dir, voice)  # one model load for all lines of the voice
        for line, target in todo:
            with wave.open(str(target), "wb") as handle:
                loaded.synthesize_wav(lines[line - 1][1], handle)
        print(f"synth: {voice}: {len(todo)} clips", file=sys.stderr)


def _parse_args(argv: Sequence[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Speak the lines of a TSV with synthetic voices.")
    parser.add_argument("--src", type=Path, required=True, help="source TSV (category, text)")
    parser.add_argument("--out", type=Path, required=True, help="folder for <voice>/<line>.wav")
    parser.add_argument("--backend", choices=("piper", "say"), required=True)
    parser.add_argument("--voices-dir", type=Path, default=Path(".tools/piper-voices"), help="folder with the Piper .onnx files")
    parser.add_argument("--limit", type=int, help="speak only the first N lines (a quick try)")
    parser.add_argument("--force", action="store_true", help="redo clips that already exist")
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    args = _parse_args(argv)
    lines = gen_lines.load_tsv(args.src)
    if args.limit:
        lines = lines[: args.limit]
    try:
        if args.backend == "say":
            run_say(lines, args.out, args.force)
        else:
            run_piper(lines, args.out, args.voices_dir, args.force)
    except SynthError as error:
        print(f"synth: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())

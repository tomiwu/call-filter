#!/usr/bin/env python3
"""Transcribe phone-line clips with the same Vosk model as the app (issue #61).

Same path as the app: the 8 kHz clip is upsampled to 16 kHz mono 16-bit, and fed to a Vosk
recognizer in chunks of 1600 samples (100 ms), as `Microphone.kt` does. A partial result is read
every 200 ms. Needs the `vosk` package, ffmpeg, and the model `vosk-model-small-pl-0.22`
(see scripts/fetch_vosk_model.sh).

Result TSV, one row per clip:  category, vosk_text, errors, ref_words, voice, line
  errors     word errors (substitutions + insertions + deletions) of vosk_text against the source line
  ref_words  word count of the source line
  line       1-based number of the source line (a blank line is not counted, as in gen_lines.load_tsv)
Partials TSV, one row each time the text so far changes:  category, voice, line, t_ms, text
  text is the finished text so far plus the current partial text.

Audio is read from files in memory only. This script never writes audio (ADR 0003).
"""

from __future__ import annotations

import argparse
import json
import multiprocessing
import os
import shutil
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Iterator, Protocol, Sequence

import gen_lines

SAMPLE_RATE_HZ = 16000
CHUNK_SAMPLES = 1600  # 100 ms, as in Microphone.kt
CHUNK_MS = CHUNK_SAMPLES * 1000 // SAMPLE_RATE_HZ
PARTIAL_EVERY_MS = 200
BYTES_PER_SAMPLE = 2


class TranscribeError(Exception):
    """A clip or a setup step failed. The message never holds audio."""


class Recognizer(Protocol):
    def accept_waveform(self, data: bytes) -> bool: ...
    def partial_result(self) -> str: ...
    def result(self) -> str: ...
    def final_result(self) -> str: ...


@dataclass(frozen=True)
class Outcome:
    text: str
    partials: list[tuple[int, str]]


def word_errors(reference: str, hypothesis: str) -> int:
    """Word-level edit distance (substitution, insertion, deletion each cost 1)."""
    ref, hyp = reference.split(), hypothesis.split()
    previous = list(range(len(hyp) + 1))
    for i, ref_word in enumerate(ref, start=1):
        current = [i]
        for j, hyp_word in enumerate(hyp, start=1):
            cost = 0 if ref_word == hyp_word else 1
            current.append(min(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost))
        previous = current
    return previous[-1]


def pcm_chunks(pcm: bytes, samples: int) -> Iterator[bytes]:
    size = samples * BYTES_PER_SAMPLE
    return (pcm[start : start + size] for start in range(0, len(pcm), size))


def _field(payload: str, key: str) -> str:
    return str(json.loads(payload).get(key, "")).strip()


def _join(parts: Sequence[str]) -> str:
    return " ".join(part for part in parts if part)


def transcribe_pcm(recognizer: Recognizer, pcm: bytes) -> Outcome:
    """Feed the PCM in app-sized chunks. Collect the final text and the partials (every 200 ms, on change)."""
    every = PARTIAL_EVERY_MS // CHUNK_MS
    finished: list[str] = []
    partials: list[tuple[int, str]] = []
    last_seen = ""
    for index, chunk in enumerate(pcm_chunks(pcm, CHUNK_SAMPLES), start=1):
        ended = recognizer.accept_waveform(chunk)
        if ended:
            finished.append(_field(recognizer.result(), "text"))
        if index % every == 0:
            current = "" if ended else _field(recognizer.partial_result(), "partial")
            so_far = _join([*finished, current])
            if so_far != last_seen and so_far:
                partials.append((index * CHUNK_MS, so_far))
            last_seen = so_far
    finished.append(_field(recognizer.final_result(), "text"))
    return Outcome(_join(finished), partials)


def result_row(category: str, reference: str, outcome: Outcome, voice: str, line: int) -> str:
    errors = word_errors(reference, outcome.text)
    return "\t".join((category, outcome.text, str(errors), str(len(reference.split())), voice, str(line)))


def partial_rows(category: str, outcome: Outcome, voice: str, line: int) -> list[str]:
    return [f"{category}\t{voice}\t{line}\t{t_ms}\t{text}" for t_ms, text in outcome.partials]


def plan_clips(
    source: Sequence[tuple[str, str]],
    available: dict[str, set[int]],
) -> list[tuple[str, int, str, str]]:
    """(voice, line, category, reference) for each clip, sorted by voice and line."""
    plan: list[tuple[str, int, str, str]] = []
    for voice in sorted(available):
        for line in sorted(available[voice]):
            if not 1 <= line <= len(source):
                raise TranscribeError(f"clip {voice}/{line:04d} has no source line (source has {len(source)})")
            category, text = source[line - 1]
            plan.append((voice, line, category, text))
    return plan


def available_clips(audio_root: Path) -> dict[str, set[int]]:
    found: dict[str, set[int]] = {}
    for path in audio_root.glob("*/*.wav"):
        if path.stem.isdigit():
            found.setdefault(path.parent.name, set()).add(int(path.stem))
    return found


def find_ffmpeg() -> str:
    found = os.environ.get("FFMPEG") or shutil.which("ffmpeg")
    if not found:
        raise TranscribeError("ffmpeg not found: install it or set FFMPEG to its path")
    return found


def upsample_to_pcm16k(ffmpeg: str, wav: Path) -> bytes:
    """The 8 kHz clip as 16 kHz mono 16-bit raw PCM, in memory (same format as the app microphone)."""
    args = [ffmpeg, "-hide_banner", "-loglevel", "error", "-nostdin", "-i", str(wav)]
    args += ["-ar", str(SAMPLE_RATE_HZ), "-ac", "1", "-f", "s16le", "-"]
    result = subprocess.run(args, capture_output=True, check=False)
    if result.returncode != 0:
        raise TranscribeError(f"ffmpeg could not read {wav.parent.name}/{wav.name}")
    return result.stdout


class _VoskRecognizer:
    """Adapter from vosk.KaldiRecognizer to [Recognizer]."""

    def __init__(self, model: object) -> None:
        import vosk  # imported late: the unit tests need no vosk

        self._inner = vosk.KaldiRecognizer(model, SAMPLE_RATE_HZ)

    def accept_waveform(self, data: bytes) -> bool:
        return bool(self._inner.AcceptWaveform(data))

    def partial_result(self) -> str:
        return self._inner.PartialResult()

    def result(self) -> str:
        return self._inner.Result()

    def final_result(self) -> str:
        return self._inner.FinalResult()


_WORKER: dict[str, object] = {}


def _init_worker(model_dir: str, audio_root: str, ffmpeg: str) -> None:
    import vosk

    vosk.SetLogLevel(-1)
    _WORKER.update(model=vosk.Model(model_dir), audio=Path(audio_root), ffmpeg=ffmpeg)


def _work(job: tuple[str, int, str, str]) -> tuple[str, list[str]]:
    voice, line, category, reference = job
    wav = Path(str(_WORKER["audio"])) / voice / f"{line:04d}.wav"
    pcm = upsample_to_pcm16k(str(_WORKER["ffmpeg"]), wav)
    outcome = transcribe_pcm(_VoskRecognizer(_WORKER["model"]), pcm)
    return result_row(category, reference, outcome, voice, line), partial_rows(category, outcome, voice, line)


def run(args: argparse.Namespace) -> int:
    source = gen_lines.load_tsv(args.src)
    plan = plan_clips(source, available_clips(args.audio))
    if not plan:
        raise TranscribeError(f"no clips in {args.audio} (expected <voice>/<line>.wav)")
    ffmpeg = find_ffmpeg()
    init = (str(args.model), str(args.audio), ffmpeg)
    with multiprocessing.Pool(args.jobs, _init_worker, init) as pool:
        results = pool.map(_work, plan, chunksize=4)  # keeps the plan order
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text("".join(row + "\n" for row, _ in results), encoding="utf-8")
    if args.partials_out:
        args.partials_out.parent.mkdir(parents=True, exist_ok=True)
        args.partials_out.write_text("".join(p + "\n" for _, rows in results for p in rows), encoding="utf-8")
    print(f"transcribe: {len(results)} clips -> {args.out}", file=sys.stderr)
    return 0


def _parse_args(argv: Sequence[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Transcribe phone-line clips with Vosk (TSV out).")
    parser.add_argument("--src", type=Path, required=True, help="source TSV (category, text) that the clips were spoken from")
    parser.add_argument("--audio", type=Path, required=True, help="folder with <voice>/<line>.wav (8 kHz, from phone_line.py)")
    parser.add_argument("--model", type=Path, required=True, help="folder of vosk-model-small-pl-0.22")
    parser.add_argument("--out", type=Path, required=True, help="result TSV")
    parser.add_argument("--partials-out", type=Path, help="partials TSV (every 200 ms, on change)")
    parser.add_argument("--jobs", type=int, default=max(1, (os.cpu_count() or 2) - 1), help="worker processes")
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    try:
        return run(_parse_args(argv))
    except TranscribeError as error:
        print(f"transcribe: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())

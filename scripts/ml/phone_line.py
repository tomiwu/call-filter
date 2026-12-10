#!/usr/bin/env python3
"""Make clean speech sound like a phone line (issue #61).

For each WAV in <raw>/<voice>/<line>.wav this writes <out>/<voice>/<line>.wav:
  1. 8 kHz, band 300-3400 Hz, mu-law round trip (G.711, as on a phone line);
  2. white noise at a random SNR of 15-30 dB (against the mean level of the clip);
  3. a random gain.
The result is 8 kHz, mono, 16-bit PCM. The random choices are seeded: same seed, same audio.

Needs ffmpeg (PATH, or the FFMPEG variable). Audio files are git-ignored (ADR 0003).
All speech is synthetic. Standard library only.
"""

from __future__ import annotations

import argparse
import hashlib
import math
import os
import random
import re
import shutil
import subprocess
import sys
import tempfile
from dataclasses import dataclass
from pathlib import Path
from typing import Sequence

SNR_RANGE_DB = (15.0, 30.0)
GAIN_RANGE_DB = (-6.0, 6.0)
LINE_RATE_HZ = 8000
BAND_LOW_HZ = 300
BAND_HIGH_HZ = 3400
PEAK_LIMIT = 0.95

_MEAN_VOLUME = re.compile(r"mean_volume:\s*(-?\d+(?:\.\d+)?|-?inf)\s*dB")


class PhoneLineError(Exception):
    """A clip could not be processed. The message names the step, never the audio."""


@dataclass(frozen=True)
class LineParams:
    snr_db: float
    gain_db: float
    noise_seed: int


@dataclass(frozen=True)
class Clip:
    voice: str
    path: Path

    @property
    def clip_id(self) -> str:
        return f"{self.voice}/{self.path.stem}"


def choose_params(seed: int, clip_id: str) -> LineParams:
    """Seeded random SNR, gain and noise seed for one clip."""
    rng = random.Random(f"call-filter:phone-line:{seed}:{clip_id}")
    return LineParams(
        snr_db=round(rng.uniform(*SNR_RANGE_DB), 2),
        gain_db=round(rng.uniform(*GAIN_RANGE_DB), 2),
        noise_seed=rng.randrange(1, 2**31),
    )


def noise_amplitude(signal_db: float, snr_db: float) -> float:
    """Amplitude a of white noise (uniform in [-a, a], RMS a/sqrt(3)) that gives [snr_db] below [signal_db]."""
    noise_db = signal_db - snr_db
    return min(1.0, math.sqrt(3) * 10 ** (noise_db / 20))


def parse_mean_volume(ffmpeg_log: str) -> float | None:
    """The mean level in dB from the volumedetect log. None for no value or for digital silence."""
    match = _MEAN_VOLUME.search(ffmpeg_log)
    if match is None or "inf" in match.group(1):
        return None
    return float(match.group(1))


def _base(ffmpeg: str) -> list[str]:
    return [ffmpeg, "-hide_banner", "-loglevel", "error", "-nostdin", "-y"]


def band_command(ffmpeg: str, source: Path, target: Path) -> list[str]:
    """8 kHz, band 300-3400 Hz, written as G.711 mu-law (the encoder is the lossy half of the round trip)."""
    chain = f"aresample={LINE_RATE_HZ},highpass=f={BAND_LOW_HZ},lowpass=f={BAND_HIGH_HZ}"
    return [*_base(ffmpeg), "-i", str(source), "-af", chain, "-ac", "1", "-c:a", "pcm_mulaw", "-f", "wav", str(target)]


def measure_command(ffmpeg: str, source: Path) -> list[str]:
    return [ffmpeg, "-hide_banner", "-nostdin", "-i", str(source), "-af", "volumedetect", "-f", "null", "-"]


def mix_command(ffmpeg: str, source: Path, target: Path, params: LineParams, amplitude: float) -> list[str]:
    """Decode the mu-law clip (the other half of the round trip), add the noise, apply the gain."""
    noise = f"anoisesrc=color=white:amplitude={amplitude:.6g}:sample_rate={LINE_RATE_HZ}:seed={params.noise_seed}"
    graph = (
        f"[0:a]aformat=sample_fmts=s16:channel_layouts=mono[speech];"
        f"[1:a]aformat=sample_fmts=s16:channel_layouts=mono[noise];"
        f"[speech][noise]amix=inputs=2:duration=first:normalize=0,"
        f"volume={params.gain_db:g}dB,alimiter=limit={PEAK_LIMIT}[out]"
    )
    return [
        *_base(ffmpeg),
        "-i", str(source),
        "-f", "lavfi", "-i", noise,
        "-filter_complex", graph,
        "-map", "[out]",
        "-ar", str(LINE_RATE_HZ), "-ac", "1", "-c:a", "pcm_s16le",
        str(target),
    ]  # fmt: skip


def _run(args: list[str], step: str) -> str:
    result = subprocess.run(args, capture_output=True, text=True, check=False)
    if result.returncode != 0:
        raise PhoneLineError(f"ffmpeg failed in step {step}: {result.stderr.strip()[-300:]}")
    return result.stderr


def process_clip(ffmpeg: str, source: Path, target: Path, seed: int, clip_id: str) -> LineParams:
    """Filter one clip. Returns the random parameters that were used."""
    params = choose_params(seed, clip_id)
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="phone-line-") as scratch:
        mulaw = Path(scratch) / "mulaw.wav"
        _run(band_command(ffmpeg, source, mulaw), "band")
        level = parse_mean_volume(_run(measure_command(ffmpeg, mulaw), "measure"))
        # Digital silence has no level: use a fixed low level, so the noise stays quiet but present.
        amplitude = noise_amplitude(level if level is not None else -60.0, params.snr_db)
        _run(mix_command(ffmpeg, mulaw, target, params, amplitude), "mix")
    return params


def list_clips(raw_root: Path) -> list[Clip]:
    """Every <voice>/<line>.wav under [raw_root], sorted by voice and line."""
    return sorted(
        (Clip(path.parent.name, path) for path in raw_root.glob("*/*.wav")),
        key=lambda clip: clip.clip_id,
    )


def find_ffmpeg() -> str:
    found = os.environ.get("FFMPEG") or shutil.which("ffmpeg")
    if not found:
        raise PhoneLineError("ffmpeg not found: install it or set FFMPEG to its path")
    return found


def _parse_args(argv: Sequence[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Make raw speech sound like a phone line.")
    parser.add_argument("--raw", type=Path, required=True, help="folder with <voice>/<line>.wav")
    parser.add_argument("--out", type=Path, required=True, help="folder for the filtered <voice>/<line>.wav")
    parser.add_argument("--seed", type=int, default=1, help="seed for SNR, gain and noise (default 1)")
    parser.add_argument("--force", action="store_true", help="redo clips that already exist")
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    args = _parse_args(argv)
    try:
        ffmpeg = find_ffmpeg()
        clips = list_clips(args.raw)
        done = 0
        for clip in clips:
            target = args.out / f"{clip.clip_id}.wav"
            if args.force or not target.exists():
                process_clip(ffmpeg, clip.path, target, args.seed, clip.clip_id)
                done += 1
    except PhoneLineError as error:
        print(f"phone_line: {error}", file=sys.stderr)
        return 1
    print(f"phone_line: {done} of {len(clips)} clips written to {args.out}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())

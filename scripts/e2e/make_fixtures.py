#!/usr/bin/env python3
"""Make the greeting and the caller fixtures (16 kHz mono 16-bit) from scenarios.tsv with a free offline voice.

macOS: `say -v Zosia`. Linux: `espeak-ng -v pl`. Output: scripts/e2e/fixtures/ (gitignored, made on demand).
The greeting is a test stand-in for Tomasz's own recorded greeting.
"""
import pathlib
import shutil
import subprocess
import sys
import wave

HERE = pathlib.Path(__file__).resolve().parent
OUT = HERE / "fixtures"
GREETING = "Dzień dobry. Tu automatyczna sekretarka. Proszę powiedzieć, w jakiej sprawie pan dzwoni."


def tts(text: str, wav: pathlib.Path) -> None:
    tmp = wav.with_suffix(".tmp.wav")
    if shutil.which("say"):
        aiff = wav.with_suffix(".aiff")
        subprocess.run(["say", "-v", "Zosia", "-o", str(aiff), text], check=True)
        subprocess.run(["afconvert", "-f", "WAVE", "-d", "LEI16@16000", "-c", "1", str(aiff), str(wav)], check=True)
        aiff.unlink()
        return
    if shutil.which("espeak-ng"):
        subprocess.run(["espeak-ng", "-v", "pl", "-w", str(tmp), text], check=True)
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", str(tmp), "-ar", "16000", "-ac", "1",
                        "-sample_fmt", "s16", str(wav)], check=True)
        tmp.unlink()
        return
    sys.exit("need `say` (macOS) or `espeak-ng` + ffmpeg (Linux)")


def pcm_of(wav: pathlib.Path) -> None:
    with wave.open(str(wav), "rb") as w:
        assert (w.getframerate(), w.getnchannels(), w.getsampwidth()) == (16000, 1, 2), wav
        wav.with_suffix(".pcm").write_bytes(w.readframes(w.getnframes()))


def main() -> None:
    OUT.mkdir(exist_ok=True)
    tts(GREETING, OUT / "greeting.wav")
    for line in (HERE / "scenarios.tsv").read_text(encoding="utf-8").splitlines():
        if not line or line.startswith("#"):
            continue
        name, _num, _contact, _greet, before, after, _expect = line.split("\t")
        for part, text in (("before", before), ("after", after)):
            if text != "-":
                wav = OUT / f"{name}.{part}.wav"
                tts(text, wav)
                pcm_of(wav)
    print(f"fixtures in {OUT}")


if __name__ == "__main__":
    main()

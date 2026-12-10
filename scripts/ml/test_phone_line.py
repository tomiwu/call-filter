"""Tests for the phone-line filter planning (issue #61). No audio tool is needed, except in the last class.

Run: python3 -m unittest discover --start-directory scripts/ml --pattern "test_*.py"
"""

import math
import os
import shutil
import sys
import tempfile
import unittest
import wave
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import phone_line  # noqa: E402


class ChooseParamsTest(unittest.TestCase):
    def test_same_seed_and_clip_give_the_same_params(self):
        self.assertEqual(phone_line.choose_params(1, "gosia/0001"), phone_line.choose_params(1, "gosia/0001"))

    def test_other_clip_or_seed_gives_other_params(self):
        base = phone_line.choose_params(1, "gosia/0001")
        self.assertNotEqual(base, phone_line.choose_params(1, "gosia/0002"))
        self.assertNotEqual(base, phone_line.choose_params(2, "gosia/0001"))

    def test_snr_is_between_15_and_30_db_and_gain_is_in_range(self):
        for index in range(300):
            params = phone_line.choose_params(7, f"voice/{index:04d}")
            self.assertTrue(15.0 <= params.snr_db <= 30.0, params)
            low, high = phone_line.GAIN_RANGE_DB
            self.assertTrue(low <= params.gain_db <= high, params)

    def test_params_vary_over_the_whole_range(self):
        snrs = [phone_line.choose_params(7, f"v/{i}").snr_db for i in range(300)]
        self.assertLess(min(snrs), 17.0)
        self.assertGreater(max(snrs), 28.0)


class NoiseLevelTest(unittest.TestCase):
    def test_amplitude_gives_the_wanted_snr(self):
        # White noise with amplitude a is uniform in [-a, a]: RMS = a / sqrt(3).
        amplitude = phone_line.noise_amplitude(signal_db=-20.0, snr_db=20.0)
        noise_db = 20 * math.log10(amplitude / math.sqrt(3))
        self.assertAlmostEqual(noise_db, -40.0, places=6)

    def test_amplitude_is_capped_at_one(self):
        self.assertEqual(1.0, phone_line.noise_amplitude(signal_db=20.0, snr_db=15.0))


class ParseMeanVolumeTest(unittest.TestCase):
    def test_reads_mean_volume(self):
        text = "[Parsed_volumedetect_0 @ 0x1] mean_volume: -23.4 dB\n[Parsed_volumedetect_0 @ 0x1] max_volume: -3.0 dB\n"
        self.assertEqual(-23.4, phone_line.parse_mean_volume(text))

    def test_no_value_gives_none(self):
        self.assertIsNone(phone_line.parse_mean_volume("nothing here"))

    def test_silence_gives_none(self):
        self.assertIsNone(phone_line.parse_mean_volume("mean_volume: -inf dB"))


class CommandTest(unittest.TestCase):
    def test_band_command_does_8k_band_and_mulaw(self):
        args = phone_line.band_command("ffmpeg", Path("a.wav"), Path("b.wav"))
        joined = " ".join(args)
        self.assertEqual("ffmpeg", args[0])
        self.assertIn("aresample=8000", joined)
        self.assertIn("highpass=f=300", joined)
        self.assertIn("lowpass=f=3400", joined)
        self.assertIn("pcm_mulaw", joined)
        self.assertEqual("b.wav", args[-1])

    def test_mix_command_has_noise_gain_and_8k_pcm_output(self):
        params = phone_line.LineParams(snr_db=20.0, gain_db=-3.5, noise_seed=42)
        args = phone_line.mix_command("ffmpeg", Path("a.wav"), Path("b.wav"), params, 0.01)
        joined = " ".join(args)
        self.assertIn("anoisesrc", joined)
        self.assertIn("seed=42", joined)
        self.assertIn("amplitude=0.01", joined)
        self.assertIn("volume=-3.5dB", joined)
        self.assertIn("pcm_s16le", joined)
        self.assertIn("-ar 8000", joined)

    def test_measure_command_uses_volumedetect(self):
        self.assertIn("volumedetect", " ".join(phone_line.measure_command("ffmpeg", Path("a.wav"))))


class ClipPathsTest(unittest.TestCase):
    def test_lists_wav_files_of_each_voice_and_builds_clip_ids(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for voice, name in (("gosia", "0002.wav"), ("gosia", "0001.wav"), ("darkman", "0001.wav")):
                (root / voice).mkdir(exist_ok=True)
                (root / voice / name).write_bytes(b"")
            (root / "gosia" / "notes.txt").write_text("x")
            clips = phone_line.list_clips(root)
            self.assertEqual(
                ["darkman/0001", "gosia/0001", "gosia/0002"],
                [clip.clip_id for clip in clips],
            )


def _ffmpeg() -> str | None:
    return os.environ.get("FFMPEG") or shutil.which("ffmpeg")


def _write_tone(path: Path, rate: int = 16000, seconds: float = 1.0, hertz: int = 1000) -> None:
    frames = bytearray()
    for index in range(int(rate * seconds)):
        sample = int(8000 * math.sin(2 * math.pi * hertz * index / rate))
        frames += sample.to_bytes(2, "little", signed=True)
    with wave.open(str(path), "wb") as out:
        out.setnchannels(1)
        out.setsampwidth(2)
        out.setframerate(rate)
        out.writeframes(bytes(frames))


@unittest.skipUnless(_ffmpeg(), "ffmpeg is not installed")
class ProcessClipTest(unittest.TestCase):
    def test_output_is_8k_mono_16bit_wav_with_the_same_length(self):
        with tempfile.TemporaryDirectory() as tmp:
            source = Path(tmp) / "in.wav"
            target = Path(tmp) / "out" / "x.wav"
            _write_tone(source)
            phone_line.process_clip(str(_ffmpeg()), source, target, seed=1, clip_id="v/0001")
            with wave.open(str(target), "rb") as out:
                self.assertEqual((1, 2, 8000), (out.getnchannels(), out.getsampwidth(), out.getframerate()))
                self.assertAlmostEqual(1.0, out.getnframes() / 8000, delta=0.1)

    def test_tone_inside_the_band_stays_and_tone_above_the_band_goes(self):
        with tempfile.TemporaryDirectory() as tmp:
            levels = {}
            for hertz in (1000, 6000):
                source = Path(tmp) / f"in{hertz}.wav"
                target = Path(tmp) / f"out{hertz}.wav"
                _write_tone(source, rate=16000, seconds=1.0, hertz=hertz)
                phone_line.process_clip(str(_ffmpeg()), source, target, seed=1, clip_id="v/0001")
                log = phone_line._run(phone_line.measure_command(str(_ffmpeg()), target), "measure")
                levels[hertz] = phone_line.parse_mean_volume(log)
            self.assertGreater(levels[1000], levels[6000] + 10)


if __name__ == "__main__":
    unittest.main()

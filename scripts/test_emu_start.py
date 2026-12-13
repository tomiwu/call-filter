"""Tests for scripts/e2e/emu-start.sh with a fake emulator and a fake adb. No emulator, no audio, no network."""

from __future__ import annotations

import os
import shutil
import subprocess
import tempfile
import time
import unittest
import uuid
from pathlib import Path

SCRIPT = Path(__file__).parent / "e2e" / "emu-start.sh"

FAKE_ADB = """#!/bin/bash
[ "$2" = sys.boot_completed ] || [ "$3" = sys.boot_completed ] && echo 1
exit 0
"""

# Stands for the emulator: it records its command line and the audio drivers of its environment.
FAKE_EMULATOR = """#!/bin/bash
{
  echo "args=$*"
  echo "all=${QEMU_AUDIO_DRV:-} in=${QEMU_AUDIO_IN_DRV:-} out=${QEMU_AUDIO_OUT_DRV:-}"
} > "$FAKE_DIR/emulator.log"
exit 0
"""


class EmuStartTest(unittest.TestCase):
    def setUp(self) -> None:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dir = Path(tmp.name)
        # The script writes out/ next to itself, so run a copy of it.
        scripts = self.dir / "scripts"
        scripts.mkdir()
        shutil.copy(SCRIPT, scripts / "emu-start.sh")
        sdk = self.dir / "sdk"
        (sdk / "platform-tools").mkdir(parents=True)
        (sdk / "emulator").mkdir()
        self.write_exec(sdk / "platform-tools" / "adb", FAKE_ADB)
        self.write_exec(sdk / "emulator" / "emulator", FAKE_EMULATOR)
        # An AVD name that no real emulator has, so the clean-up of the script finds no process.
        self.avd = f"cftest-{uuid.uuid4().hex[:8]}"
        self.env = {
            **os.environ,
            "FAKE_DIR": str(self.dir),
            "ANDROID_HOME": str(sdk),
            "HOME": str(self.dir),
            "ANDROID_SERIAL": "emulator-5554",
        }
        for name in ("QEMU_AUDIO_DRV", "QEMU_AUDIO_IN_DRV", "QEMU_AUDIO_OUT_DRV"):
            self.env.pop(name, None)

    def write_exec(self, path: Path, text: str) -> None:
        path.write_text(text)
        path.chmod(0o755)

    def start(self, **env: str) -> dict[str, str]:
        """Run emu-start.sh and return the lines that the fake emulator wrote."""
        result = subprocess.run(
            ["bash", str(self.dir / "scripts" / "emu-start.sh"), self.avd],
            env={**self.env, **env}, capture_output=True, text=True, timeout=60,
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        log = self.dir / "emulator.log"
        for _ in range(100):
            if log.exists() and log.read_text().count("\n") >= 2:
                break
            time.sleep(0.05)
        lines = dict(line.split("=", 1) for line in log.read_text().splitlines())
        return lines

    def test_seam_phase_keeps_host_audio_off(self) -> None:
        got = self.start()
        self.assertNotIn("-allow-host-audio", got["args"].split())
        self.assertTrue(got["all"].startswith("none"), got["all"])

    def test_mic_phase_allows_host_audio_input(self) -> None:
        got = self.start(QEMU_AUDIO_IN_DRV="coreaudio", QEMU_AUDIO_OUT_DRV="none")
        self.assertIn("-allow-host-audio", got["args"].split())

    def test_mic_phase_keeps_the_output_off(self) -> None:
        got = self.start(QEMU_AUDIO_IN_DRV="coreaudio", QEMU_AUDIO_OUT_DRV="none")
        self.assertIn("in=coreaudio out=none", got["all"])

    def test_output_only_setting_does_not_allow_host_input(self) -> None:
        got = self.start(QEMU_AUDIO_OUT_DRV="none")
        self.assertNotIn("-allow-host-audio", got["args"].split())

    def test_input_driver_none_does_not_allow_host_input(self) -> None:
        got = self.start(QEMU_AUDIO_IN_DRV="none", QEMU_AUDIO_OUT_DRV="none")
        self.assertNotIn("-allow-host-audio", got["args"].split())

    def test_mic_phase_keeps_the_other_arguments(self) -> None:
        args = self.start(QEMU_AUDIO_IN_DRV="coreaudio", QEMU_AUDIO_OUT_DRV="none")["args"].split()
        for expected in ("-no-window", "-no-snapshot", "-avd", self.avd, "-port", "5554"):
            self.assertIn(expected, args)


if __name__ == "__main__":
    unittest.main()

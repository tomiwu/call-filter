"""Fetches the pinned Vosk Polish model into phone/src/main/assets. CI never runs the download.

Usage: python3 -I scripts/vosk_model.py [--dest DIR]
The model zip is checked against a pinned SHA-256 before anything is unpacked.
The unpacked model is git-ignored (see .gitignore). It holds no call audio.
"""

from __future__ import annotations

import argparse
import hashlib
import shutil
import sys
import tempfile
import urllib.request
import zipfile
from pathlib import Path

MODEL_NAME = "vosk-model-small-pl-0.22"
MODEL_URL = f"https://alphacephei.com/vosk/models/{MODEL_NAME}.zip"
MODEL_SHA256 = "c4cd16498ea544f446f9e9a55cbd602b71cfe5a2b6f2b0834d81e1b6fce15f0d"
DEFAULT_DEST = Path(__file__).resolve().parents[1] / "phone/src/main/assets"
# vosk-android StorageService copies an asset directory only when it has a "uuid" file.
UUID_FILE = "uuid"


class ModelError(Exception):
    """The model download or its content is not usable."""


def sha256_of(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def verify_sha256(path: Path, expected: str) -> None:
    actual = sha256_of(path)
    if actual != expected:
        raise ModelError(f"checksum mismatch for {path.name}: expected {expected}, got {actual}")


def safe_members(archive: zipfile.ZipFile, root: Path) -> list[zipfile.ZipInfo]:
    """Returns the members of the zip. Fails if a member would leave [root] or the model folder."""
    members = archive.infolist()
    for member in members:
        target = (root / member.filename).resolve()
        if not target.is_relative_to(root.resolve()):
            raise ModelError(f"unsafe path in archive: {member.filename}")
        if Path(member.filename).parts[:1] != (MODEL_NAME,):
            raise ModelError(f"unexpected path in archive: {member.filename}")
    return members


def unpack(zip_path: Path, dest: Path, uuid: str) -> Path:
    """Unpacks [zip_path] into [dest]/MODEL_NAME. Replaces an older copy."""
    target = dest / MODEL_NAME
    dest.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=dest, prefix=".unpack-") as scratch:
        scratch_dir = Path(scratch)
        with zipfile.ZipFile(zip_path) as archive:
            archive.extractall(scratch_dir, safe_members(archive, scratch_dir))
        (scratch_dir / MODEL_NAME / UUID_FILE).write_text(uuid + "\n", encoding="utf-8")
        shutil.rmtree(target, ignore_errors=True)
        (scratch_dir / MODEL_NAME).rename(target)
    return target


def fetch(url: str, dest: Path, expected_sha256: str) -> Path:
    """Downloads [url] to a scratch folder, checks the checksum, then unpacks."""
    with tempfile.TemporaryDirectory(prefix="vosk-model-dl-") as scratch:
        zip_path = Path(scratch) / f"{MODEL_NAME}.zip"
        with urllib.request.urlopen(url) as response, zip_path.open("wb") as out:  # noqa: S310
            shutil.copyfileobj(response, out)
        verify_sha256(zip_path, expected_sha256)
        return unpack(zip_path, dest, expected_sha256[:32])


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--dest", type=Path, default=DEFAULT_DEST, help="assets directory")
    args = parser.parse_args(argv)
    try:
        target = fetch(MODEL_URL, args.dest, MODEL_SHA256)
    except (ModelError, OSError, zipfile.BadZipFile) as error:
        print(f"vosk model fetch failed: {error}", file=sys.stderr)
        return 1
    print(f"vosk model ready: {target}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

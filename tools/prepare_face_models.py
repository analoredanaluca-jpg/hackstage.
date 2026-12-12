"""Prepare the two InsightFace buffalo_l models for local Android research builds."""
import argparse
import hashlib
from pathlib import Path
import shutil
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
URL = "https://github.com/deepinsight/insightface/releases/download/v0.7/buffalo_l.zip"
SHA256 = "80ffe37d8a5940d59a7384c201a2a38d4741f2f3c51eef46ebb28218a7b0ca2f"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--non-commercial-research", required=True, action="store_true",
                        help="Confirm use under the InsightFace pretrained model terms.")
    parser.parse_args()
    archive = ROOT / ".gradle/face-test/buffalo_l.zip"
    archive.parent.mkdir(parents=True, exist_ok=True)
    if not archive.exists():
        part = archive.with_suffix(".part")
        urllib.request.urlretrieve(URL, part)
        part.replace(archive)
    with archive.open("rb") as file:
        if hashlib.file_digest(file, "sha256").hexdigest() != SHA256:
            raise SystemExit(f"Unexpected download checksum. Remove {archive} and retry.")
    output = ROOT / "app/face-models"
    output.mkdir(exist_ok=True)
    with zipfile.ZipFile(archive) as models:
        for name in ("det_10g.onnx", "w600k_r50.onnx"):
            dest = output / name
            tmp = dest.with_suffix(".tmp")
            with models.open(name) as src, tmp.open("wb") as file:
                shutil.copyfileobj(src, file)
            tmp.replace(dest)
            print(dest)


if __name__ == "__main__":
    main()

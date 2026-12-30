#!/usr/bin/env python3
"""Prepares the sign pictures (signs/<number>.webp) listed in sign-credits.json.

    python scripts/build_sign_images.py --cache <dir>     needs Pillow and PyMuPDF 1.26.7

Pictures come from Wikimedia Commons; the sign without a file there is cut from the bundled Appendix 1.
Files already in the cache as <number>.png are not downloaded again.
"""
import argparse
import io
import json
import pathlib
import time
import urllib.parse
import urllib.request

import fitz
from PIL import Image

REFERENCE = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets/reference"
SIZE = 256
FROM_APPENDIX = {"6.22": (104, (264, 89, 359, 140))}
AGENT = {"User-Agent": "sign-catalog-builder/1.0"}


def picture(credit, cache):
    number = credit["number"]
    if number in FROM_APPENDIX:
        page, box = FROM_APPENDIX[number]
        with fitz.open(REFERENCE / "appendix-road-signs-2025-07.pdf") as document:
            data = document[page - 51].get_pixmap(clip=fitz.Rect(box), dpi=200).tobytes("png")
        return Image.open(io.BytesIO(data)).convert("RGBA")
    path = cache / f"{number}.png"
    if not path.exists():
        url = "https://commons.wikimedia.org/wiki/Special:FilePath/" + urllib.parse.quote(credit["file"]) + "?width=500"
        path.write_bytes(urllib.request.urlopen(urllib.request.Request(url, headers=AGENT), timeout=30).read())
        time.sleep(0.3)
    return Image.open(path).convert("RGBA")


def main():
    options = argparse.ArgumentParser(description=__doc__)
    options.add_argument("--cache", type=pathlib.Path, required=True)
    cache = options.parse_args().cache
    cache.mkdir(parents=True, exist_ok=True)
    credits = json.loads((REFERENCE / "sign-credits.json").read_text(encoding="utf-8"))
    numbers = {sign["number"] for sign in json.loads((REFERENCE / "signs.json").read_text(encoding="utf-8"))["signs"]}
    assert {credit["number"] for credit in credits} == numbers
    target = REFERENCE / "signs"
    target.mkdir(exist_ok=True)
    for credit in credits:
        image = picture(credit, cache)
        image.thumbnail((SIZE, SIZE), Image.LANCZOS)
        image.save(target / f"{credit['number']}.webp", quality=88, method=6)
    print(len(credits), "рисунков,", sum(f.stat().st_size for f in target.iterdir()) // 1024, "КБ")


if __name__ == "__main__":
    main()

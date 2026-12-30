#!/usr/bin/env python3
"""Compares the bundled Rules and KoAP texts word by word with the official portal pravo.gov.ru.

    python scripts/verify_official.py [--cache <dir>]

Superscript numbers (12.21.1, 2.1.1(1)) are flattened on the portal, so punctuation inside numbers is ignored.
Exit code 1 means an unexplained difference: read it before the next release.
"""
import argparse
import difflib
import json
import pathlib
import re
import sys
import tempfile

import official

REFERENCE = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets/reference"
LATIN = str.maketrans("aceopxykmhtb", "асеорхукмнтв")


def words(text):
    text = re.sub(r"\bN(?=\s?\d)|№", " ", text).lower().replace("ё", "е").replace("<*>", " ").translate(LATIN)
    text = re.sub(r"(?<=\d)[.()\-](?=\d)", "", text)
    text = re.sub(r"\((\d)\)", r"\1", text)
    return re.findall(r"[a-zа-я]+|\d+", text)


def missing(item, haystack):
    """Runs of our words that the official text does not contain in this place."""
    found = []
    for line in item["text"].split("\n"):
        ours = words(line)
        if not ours or " ".join(ours) in haystack:
            continue
        near = max(haystack.lines_with(ours), key=lambda other: difflib.SequenceMatcher(None, ours, other, False).ratio(),
                   default=[])
        for tag, a, b, c, d in difflib.SequenceMatcher(None, ours, near, False).get_opcodes():
            if tag != "equal":
                found.append((" ".join(ours[a:b])[:90], " ".join(near[c:d])[:90]))
    return found


class Text:
    def __init__(self, lines):
        self.lines = [words(official.unmarked(line)) for line in lines]
        self.all = " " + " ".join(" ".join(line) for line in self.lines if line) + " "

    def __contains__(self, phrase):
        return f" {phrase} " in self.all

    def lines_with(self, ours):
        wanted = set(ours)
        return sorted((line for line in self.lines if line), key=lambda line: -len(wanted & set(line)) / (len(wanted | set(line))))[:5]


def expected(document, ours, theirs):
    """Differences that change nothing: repealed marks, footnote signs, notes about later decrees."""
    joined = f"{ours} {theirs}"
    if re.fullmatch(r"с \d+ \w+ \d{4} года", ours) and not theirs:
        return True
    return bool(re.search(r"утратил|исключен|федеральн\w+ закон|постановлени|сноск|действ", joined)) \
        or ours.replace(" ", "") == theirs.replace(" ", "") or not (ours + theirs).strip("0123456789 ")


def main():
    options = argparse.ArgumentParser(description=__doc__)
    options.add_argument("--cache", type=pathlib.Path, default=pathlib.Path(tempfile.gettempdir()) / "p10-law-cache")
    cache = options.parse_args().cache
    sys.stdout.reconfigure(encoding="utf-8")
    failed = 0
    for name, url, file in (("law-pdd.json", official.PDD, "official-pdd.html"),
                            ("law-koap-12.json", official.KOAP, "official-koap.rtf")):
        book = json.loads((REFERENCE / name).read_text(encoding="utf-8"))
        text = Text(official.paragraphs(url, cache / file))
        # The portal's text has no list of vehicle faults: it stays checked only against the site it came from.
        items = [item for item in book["items"] if item["id"][0].isdigit()]
        differences = [(item["id"], pair) for item in items for pair in missing(item, text)]
        serious = [d for d in differences if not expected(book["document"], *d[1])]
        print(f"{book['document']}: сверено {len(items)} из {len(book['items'])} записей, расхождений {len(serious)}, служебных {len(differences) - len(serious)}")
        for number, (ours, theirs) in serious:
            print(f"  {number}: у нас «{ours}», на портале «{theirs}»")
        failed += len(serious)
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()

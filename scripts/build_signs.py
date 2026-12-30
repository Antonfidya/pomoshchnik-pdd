#!/usr/bin/env python3
"""Builds the road sign book (signs.json) from the official Appendix 1 to the Rules at pravo.gov.ru.

    python scripts/build_signs.py [--cache <dir>] [--print]

Titles, meanings and notes are verbatim. Points of the Rules are found by the numbers they mention.
FINES names the penalties for ignoring a sign; it is an editorial table checked against chapter 12 of the KoAP.
"""
import argparse
import json
import pathlib
import re
import sys
import tempfile

import official

ROOT = pathlib.Path(__file__).resolve().parent.parent
REFERENCE = ROOT / "app/src/main/assets/reference"
NUM = r"(?<![\d.])[1-8]\.\d+(?:\.\d+)*(?!\d)"
RUN = rf"{NUM}(?:\s*[-–]\s*{NUM})?"
LIST = rf"{RUN}(?:\s*(?:,|и|или|либо|и \(или\))\s*(?:знак\w*\s+)?{RUN})*"
NAMED = rf"{LIST}(?:\s*\"[^\"]*\")?"
MENTION = re.compile(rf"(?i)(?:знак|табличк)\w*\s+(?:соответственно\s+)?({NAMED}(?:\s*(?:,|и|или|либо|и \(или\))\s*{NAMED})*)")
TITLE = re.compile(rf"({LIST})\*?\s*\"([^\"]+)\"\.?")
# The newest plates are described only by a range and one general note.
SPLIT = {"8.4.3": ["8.4.3.1", "8.4.3.2"], "8.4.7": ["8.4.7.1", "8.4.7.2"]}

WRONG_WAY = "12.16/1"
FINES = {
    "1.1 1.2 1.3.1 1.3.2 1.4.1 1.4.2 1.4.3 1.4.4 1.4.5 1.4.6": "12.10/1 12.10/2",
    "1.22 5.19.1 5.19.2": "12.18 12.19/3",
    "2.4": "12.13/2", "2.5": "12.13/2 12.16/1",
    "3.1": "12.16/1 12.16/3",
    "3.2 3.3 3.5 3.6 3.7 3.8 3.13 3.14 3.15 3.16 3.17.1 3.17.2 3.17.3 3.18.1 3.32 3.33 3.34": "12.16/1",
    "3.4": "12.16/6 12.16/7 12.16/8",
    "3.9 3.35": "12.29/2", "3.10": "12.29/1",
    "3.11 3.12": "12.21.1/11",
    "3.18.2 3.19": "12.16/2",
    "3.20 3.22": "12.15/4 12.15/5",
    "3.24 5.31": "12.9/2 12.9/3 12.9/4 12.9/5",
    "3.26": "12.20",
    "3.27 3.28 3.29 3.30 5.27": "12.16/4 12.16/5",
    "4.1.1 4.1.2 4.1.4": "12.16/1 12.16/2", "4.1.3 4.1.5 4.1.6 4.2.1 4.2.2 4.2.3 4.3 4.6 4.8.1 4.8.2 4.8.3": "12.16/1",
    "4.4.1 4.5.1 4.5.2 4.5.4 4.5.5": "12.15/2",
    "5.1": "12.11/1 12.11/2 12.11/3",
    "5.5 5.7.1 5.7.2": "12.16/3",
    "5.11.1 5.14.1": "12.17/1.1 12.17/1.2",
    "5.15.1 5.15.2": "12.16/1",
    "5.16 5.17 5.18": "12.19/3.1",
    "5.21": "12.28/1 12.28/2",
    "6.16": "12.12/2", "8.17": "12.19/2",
}


def key(number):
    return [int(part) for part in number.split(".")]


def main():
    options = argparse.ArgumentParser(description=__doc__)
    options.add_argument("--cache", type=pathlib.Path, default=pathlib.Path(tempfile.gettempdir()) / "p10-law-cache")
    options.add_argument("--print", action="store_true")
    options = options.parse_args()
    sys.stdout.reconfigure(encoding="utf-8")

    pages = json.loads((ROOT / "scripts/signs-appendix-index.json").read_text(encoding="utf-8"))
    page_of, known = {}, set()
    for page in pages:
        for number in page["numbers"]:
            for each in SPLIT.get(number, [number]):
                known.add(each)
                page_of.setdefault(each, page["page"])

    def numbers(text):
        result = set()
        for first, last in re.findall(rf"({NUM})(?:\s*[-–]\s*({NUM}))?", text):
            for end in filter(None, (first, last)):
                result |= {n for n in known if n == end or n.startswith(end + ".")}
            if last:
                result |= {n for n in known if key(first) <= key(n) <= key(last)}
        return result

    lines = official.paragraphs(official.PDD, options.cache / "official-pdd.html")
    start = lines.index("1. Предупреждающие знаки")
    end = next(i for i, line in enumerate(lines) if line.startswith("ПРИЛОЖЕНИЕ № 2"))
    categories, signs, notes = [], {}, []
    prefix = open_heads = None
    for raw in lines[start:end]:
        if "(Абзац не действует" in raw:
            continue
        line = re.sub(r"\s+", " ", official.unmarked(raw)).strip()
        if not line or set(line) == {"_"} or re.match(r"(?i)(абзац[.;]?$|\* нумерация|примечание\.$)", line):
            continue
        heading = re.fullmatch(r"([1-8])\. ([А-Я][^.]+)", line)
        if heading and int(heading[1]) == len(categories) + 1:
            categories.append(dict(title=heading[2], intro=""))
            prefix = open_heads = None
            continue
        # Several signs can share a line: «8.5.1 "…", 8.5.2 "…", 8.5.3 "…". Указывают …».
        titles, at = [], 0
        while title := TITLE.match(line, at):
            titles.append(title)
            at = title.end() + len(re.match(r"[\s,]*", line[title.end():])[0])
        if titles:
            rest = line[at:].strip(" .")
            open_heads = []
            for title in titles:
                for number in numbers(title[1]):
                    assert number not in signs, number
                    signs[number] = dict(number=number, title=title[2], category=len(categories), text=rest)
                    open_heads.append(number)
            prefix = None
            continue
        if re.match(NUM, line):
            assert prefix, line
            listed, rest = line.split(" - ", 1) if not re.match(rf"{NUM} - {NUM}", line) else \
                re.match(rf"((?:{LIST})) - (.+)", line).groups()
            notes.append((numbers(listed), f"{prefix} {rest}"))
        elif prefix and line.startswith("для знаков"):
            notes.append((numbers(MENTION.search(line)[1]), f"{prefix} {line}"))
        elif line.endswith(":") and "знаков" in line and not MENTION.search(line):
            prefix = line
        elif open_heads and (line.startswith("экологический класс") or line.startswith("Указывает, что")):
            for number in open_heads:
                signs[number]["text"] += "\n" + line
        elif line.startswith(("Знак устанавливается", "Если на знаке, установленном перед дополнительной полосой")):
            notes.append((set(open_heads), line))
        elif MENTION.search(line):
            notes.append((set().union(*(numbers(m[1]) for m in MENTION.finditer(line))), line))
            prefix = None
        else:
            categories[-1]["intro"] = (categories[-1]["intro"] + "\n" + line).strip()
            prefix = None

    assert set(signs) == known, (sorted(known - set(signs)), sorted(set(signs) - known))
    for sign in signs.values():
        sign["text"] = sign["text"] + "." if sign["text"] and sign["text"][-1] not in ".:;" else sign["text"]

    rules = json.loads((REFERENCE / "law-pdd.json").read_text(encoding="utf-8"))
    points = [(item["id"], set().union(*(numbers(m[1]) for m in MENTION.finditer(item["text"])), set()))
              for item in rules["items"]]
    words = dict(line.split("|")[0:3:2] for line in
                 (ROOT / "scripts/sign-words.txt").read_text(encoding="utf-8").splitlines() if line.strip())
    fines = {number: rules_.split() for signs_, rules_ in FINES.items() for number in signs_.split()}
    known_fines = {a["number"] + (f"/{r['part']}" if "part" in r else "")
                   for a in json.loads((REFERENCE / "fines.json").read_text(encoding="utf-8"))["articles"] for r in a["rules"]}
    assert set(fines) <= known and {f for each in fines.values() for f in each} <= known_fines
    # A sign and the signs its own text or a short note names together with it.
    links = {number: set() for number in known}
    for sign in signs.values():
        for number in set().union(*(numbers(m[1]) for m in MENTION.finditer(sign["text"])), set()):
            if number != sign["number"] and len(numbers(number)) == 1:
                links[sign["number"]].add(number)
                links[number].add(sign["number"])

    result = []
    for number in sorted(signs, key=key):
        sign = signs[number]
        extra = dict(
            notes=[re.sub(";$", ".", text) for named, text in notes if number in named],
            points=[point for point, named in points if number in named],
            related=sorted(links[number], key=key),
            fines=fines.get(number, []),
            words=words.get(number, words.get(re.sub(r"\.\d$", "", number), "")),
        )
        result.append({**sign, **{k: v for k, v in extra.items() if v}, "page": page_of[number]})
    book = dict(edition=rules["edition"], source="http://pravo.gov.ru/proxy/ips/?docbody=&nd=102026836",
                categories=categories, signs=result)
    (REFERENCE / "signs.json").write_text(json.dumps(book, ensure_ascii=False, indent=1) + "\n", encoding="utf-8", newline="\n")
    print("знаков", len(result), "без текста", [s["number"] for s in result if not s["text"]])
    if options.print:
        for category in categories:
            print("#", category["title"], "::", category["intro"][:300])
        for sign in result:
            print(sign["number"], "|", sign["title"], "|", sign["text"][:110].replace("\n", " / "), "| прим", len(sign.get("notes", [])),
                  "| п.", *sign.get("points", []), "| св.", *sign.get("related", []), "| шт.", *sign.get("fines", []))


if __name__ == "__main__":
    main()

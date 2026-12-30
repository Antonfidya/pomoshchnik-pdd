"""Checks the textbook topics: structure, references to points of the rules, signs and scenes.

Usage: python -X utf8 scripts/check_textbook.py [topic.json ...]
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app/src/main/assets"
KINDS = {"text", "list", "rule", "life", "mistake", "advice", "signs", "scene"}
BLOCK_KEYS = {"kind", "title", "text", "items", "points", "signs", "scene"}


def load(path):
    return json.loads(path.read_text(encoding="utf-8"))


def check(path, points, signs, scenes):
    problems = []
    topic = load(path)

    def bad(place, message):
        problems.append(f"{path.name}: {place}: {message}")

    def references(place, block):
        for point in block.get("points", []):
            if point not in points:
                bad(place, f"нет пункта {point}")
        for sign in block.get("signs", []):
            if sign not in signs:
                bad(place, f"нет знака {sign}")
        if block.get("scene") and block["scene"] not in scenes:
            bad(place, f"нет сцены {block['scene']}")

    if set(topic) != {"id", "order", "title", "summary", "minutes", "sections", "checks"}:
        bad("тема", f"поля {sorted(topic)}")
        return problems
    if path.stem != f"{topic['order']:02d}-{topic['id']}":
        bad("тема", "имя файла не совпадает с order и id")
    for section in topic["sections"]:
        if not section["blocks"]:
            bad(section["title"], "пустой раздел")
        for index, block in enumerate(section["blocks"]):
            place = f"{section['title']} #{index + 1}"
            if set(block) - BLOCK_KEYS or block.get("kind") not in KINDS:
                bad(place, f"неизвестный блок {block.get('kind')} {sorted(block)}")
                continue
            kind = block["kind"]
            needed = {"list": "items", "signs": "signs", "scene": "scene", "rule": "points"}.get(kind, "text")
            if not block.get(needed):
                bad(place, f"в блоке {kind} пусто поле {needed}")
            if kind == "rule" and not block.get("text"):
                bad(place, "правило без объяснения")
            references(place, block)
    if not 3 <= len(topic["checks"]) <= 8:
        bad("checks", "нужно от 3 до 8 вопросов")
    for item in topic["checks"]:
        if not 2 <= len(item["options"]) <= 4 or not 0 <= item["answer"] < len(item["options"]) or not item["why"]:
            bad(item["question"], "ошибка в вариантах или ответе")
        references(item["question"], item)
    return problems


def main():
    points = {item["id"] for item in load(ASSETS / "reference/law-pdd.json")["items"]}
    signs = {sign["number"] for sign in load(ASSETS / "reference/signs.json")["signs"]}
    scenes = set(re.findall(r"^- `([a-z-]+)`", (ROOT / "docs/TEXTBOOK.md").read_text(encoding="utf-8"), re.M))
    paths = [Path(name) for name in sys.argv[1:]] or sorted((ASSETS / "learn/topics").glob("*.json"))
    problems = [line for path in paths for line in check(path, points, signs, scenes)]
    print("\n".join(problems) or f"Тем: {len(paths)}, ошибок нет")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())

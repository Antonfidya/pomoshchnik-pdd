#!/usr/bin/env python3
"""Builds the fine cards (fines.json) from the bundled text of chapter 12 of the KoAP.

    python scripts/build_fines.py [--print]

Every amount is read from the statute text: numerals written in words become digits.
fine-articles.txt gives the everyday title and search words, fine-titles.txt the short names of parts.
"""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
REFERENCE = ROOT / "app/src/main/assets/reference"
TITLES = ROOT / "scripts/fine-titles.txt"

# The date from which the text of every article is the current one, and the wider checked periods.
IN_FORCE_FROM = "2026-12-11"
CHECKED_THROUGH = "2026-12-30"
CHECKED_FROM = {"12.6": "2025-01-01", "12.9": "2025-01-01", "12.12": "2025-01-01", "12.18": "2025-01-01",
                "12.36.1": "2025-01-01", "12.37": "2026-03-23"}

# KoAP, article 32.2, part 1.3: within thirty days 75 % of the fine may be paid, except for these offences.
FULL_PRICE = {"12.1/1.1", "12.7/2", "12.7/4", "12.8", "12.9/6", "12.9/7", "12.10", "12.12/3", "12.15/5", "12.16/3.1",
              "12.23/4", "12.23/5", "12.23/6", "12.24", "12.26", "12.27/3"}

GROUPS = [
    ("Скорость", "12.9"),
    ("Светофор, перекрёстки, переезды", "12.10 12.12 12.13"),
    ("Обгон, встречная и манёвры", "12.11 12.14 12.15 12.17 12.28"),
    ("Знаки и разметка", "12.16"),
    ("Остановка и стоянка", "12.19"),
    ("Пешеходы и пассажиры", "12.18 12.23 12.29 12.30"),
    ("Документы, номера, ОСАГО", "12.1 12.2 12.3 12.7 12.37"),
    ("Опьянение", "12.8 12.26"),
    ("Ремни, телефон, свет", "12.6 12.20 12.36.1"),
    ("ДТП и требования инспектора", "12.24 12.25 12.27"),
    ("Техническое состояние", "12.4 12.5"),
    ("Грузы и платные дороги", "12.21 12.21.1 12.21.2 12.21.3 12.21.4 12.21.5"),
    ("Перевозчики, дороги, обучение", "12.22 12.31 12.31.1 12.32 12.32.1 12.33 12.34 12.35"),
]

UNITS = {
    "один одна одного одной одну": 1, "два две двух": 2, "три трех": 3, "четыре четырех": 4, "пять пяти": 5,
    "шесть шести": 6, "семь семи": 7, "восемь восьми": 8, "девять девяти": 9, "десять десяти": 10,
    "двенадцать двенадцати": 12, "пятнадцать пятнадцати": 15, "восемнадцать восемнадцати": 18,
    "двадцать двадцати": 20, "тридцать тридцати": 30, "сорок сорока": 40, "пятьдесят пятидесяти": 50,
    "шестьдесят шестидесяти": 60, "семьдесят семидесяти": 70, "восемьдесят восьмидесяти": 80, "девяносто": 90,
    "сто ста": 100, "двести двухсот": 200, "триста трехсот": 300, "четыреста четырехсот": 400,
    "пятьсот пятисот": 500, "шестьсот шестисот": 600, "семьсот семисот": 700, "восемьсот восьмисот": 800,
    "девятьсот девятисот": 900,
}
VALUE = {word: value for words, value in UNITS.items() for word in words.split()}
SCALE = {"тысяча": 1000, "тысячи": 1000, "тысяч": 1000, "миллион": 10 ** 6, "миллиона": 10 ** 6, "миллионов": 10 ** 6}
WORD = "|".join(sorted([*VALUE, *SCALE], key=len, reverse=True))
NUMERAL = re.compile(rf"\b(?:{WORD})(?:\s+(?:{WORD}))*\b", re.I)


def digits(match):
    total = current = 0
    for word in match.group().lower().split():
        if word in SCALE:
            total += (current or 1) * SCALE[word]
            current = 0
        else:
            current += VALUE[word]
    return f"{total + current:,}".replace(",", "\u00a0")


N = r"(\d[\d\u00a0]*)"
TERM = r"(час\w*|сут\w*|месяц\w*|год\w*|лет)"
FORMS = {"год": ("год", "года", "лет"), "лет": ("год", "года", "лет"), "мес": ("месяц", "месяца", "месяцев"),
         "час": ("час", "часа", "часов"), "сут": ("сутки", "суток", "суток")}


def form(number, word):
    one, few, many = FORMS[word[:3]]
    number = int(number.replace("\u00a0", ""))
    if number % 10 == 1 and number % 100 != 11:
        return one
    return few if number % 10 in (2, 3, 4) and number % 100 not in (12, 13, 14) else many


def sanction(text):
    text = re.sub(r"^(?:влечет|влекут)\s+", "", text.strip().rstrip("."))
    text = text.replace("ё", "е").replace("от полутора до двух лет", "от 1,5 до 2 лет")
    text = text.replace("от одного года до полутора лет", "от 1 до 1,5 лет")
    text = re.sub(r"(?:в случае|в случаях) фиксации административного правонарушения работающими в автоматическом режиме "
                  r"специальными техническими средствами, имеющими функции фото- и киносъемки, видеозаписи,?"
                  r"(?: или средствами фото- и киносъемки, видеозаписи)?,?", "при фиксации камерой", text)
    text = NUMERAL.sub(digits, text)
    text = re.sub(rf"(?:в размере )?от {N} до {N} рублей", "\\1–\\2 ₽", text)
    text = re.sub(rf"(?:в размере )?{N} рублей", "\\1 ₽", text)
    text = re.sub(r"на срок от 1,5 до 2 лет", "на 1,5–2 года", text)
    text = re.sub(r"на срок от 1 до 1,5 лет", "на 1–1,5 года", text)
    text = re.sub(rf"на срок от {N} до {N} {TERM}", lambda m: f"на {m[1]}–{m[2]} {form(m[2], m[3])}", text)
    text = re.sub(rf"на срок до {N} {TERM}", lambda m: f"до {m[1]} {'суток' if m[2].startswith('сут') else m[2]}", text)
    text = re.sub(rf"на срок {N} {TERM}", lambda m: f"на {m[1]} {form(m[1], m[2])}", text)
    text = text.replace("наложение административного штрафа", "штраф")
    text = text.replace("права управления транспортными средствами", "прав")
    text = text.replace("права управления транспортным средством", "прав")
    text = text.replace(" - ", " — ")
    return text[:1].upper() + text[1:]


def discount(number, key, text):
    """The reduced sum when the sanction is one plain amount, «25%» for the other sums, None when there is no discount."""
    if number in FULL_PRICE or key in FULL_PRICE or "₽" not in text:
        return None
    amounts = re.findall(r"[\d\u00a0]*\d(?= ₽)", text)
    if len(amounts) != 1 or "–" in text:
        return "25%"
    reduced = int(amounts[0].replace("\u00a0", "")) * 0.75
    whole = f"{reduced:,.2f}".replace(",", "\u00a0").replace(".", ",").removesuffix(",00")
    return f"{whole} ₽"


PART = re.compile(r"^(\d+(?:\.\d+)*)\.\s+(.*)$")


def parts(article):
    """Pairs a described offence with the sanction paragraph that follows it."""
    part, condition, result, notes = None, [], [], []
    for line in article["text"].split("\n"):
        if re.match(r"(?i)примечани", line):
            condition = None
        if condition is None:
            notes.append(line)
            continue
        if re.match(r"(?i)\d[\d.]*( - \d[\d.]*)?\. утратил", line):
            assert not condition, (article["id"], condition)
            continue
        numbered = PART.match(line)
        if numbered:
            assert not condition, (article["id"], condition)
            part, line, condition = numbered[1], numbered[2], []
        if re.match("влечет|влекут", line):
            assert condition, (article["id"], line)
            text = " ".join(condition).rstrip(" -,")
            result.append(dict(part=part, condition=text[:1].upper() + text[1:] + ".", sanction=sanction(line)))
            condition = []
        else:
            condition.append(line)
    assert not condition, (article["id"], condition)
    return result, [line for line in notes if not re.match(r"(?i)примечани[ея]\.? утратил", line)]


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    book = json.loads((REFERENCE / "law-koap-12.json").read_text(encoding="utf-8"))
    names = {}
    if TITLES.exists():
        for line in TITLES.read_text(encoding="utf-8").splitlines():
            if line.strip():
                key, title, words = (line.split("|") + ["", ""])[:3]
                names[key] = (title.strip(), words.strip())
    index = {}
    for line in (ROOT / "scripts/fine-articles.txt").read_text(encoding="utf-8").splitlines():
        number, title, terms, _ = line.split("|")
        index[number] = (title, terms)
    group = {number: name for name, numbers in GROUPS for number in numbers.split()}
    articles, used = [], set()
    for item in book["items"]:
        number = item["id"]
        rules, notes = parts(item)
        for rule in rules:
            key = number + (f"/{rule['part']}" if rule["part"] else "")
            used.add(key)
            title, words = names.get(key, ("", ""))
            if title:
                rule["title"] = title
            if words:
                rule["words"] = words
            if reduced := discount(number, key, rule["sanction"]):
                rule["reduced"] = reduced
            if rule["part"] is None:
                del rule["part"]
        articles.append(dict(number=number, title=index[number][0], words=index[number][1], group=group[number],
                             verifiedFrom=CHECKED_FROM.get(number, IN_FORCE_FROM), url=item["url"], rules=rules,
                             **(dict(notes="\n".join(notes)) if notes else {})))
    unknown = set(names) - used
    assert not unknown, unknown
    assert set(group) == set(index) == {a["number"] for a in articles}
    assert FULL_PRICE <= used | set(index), FULL_PRICE - used
    data = dict(edition=book["edition"], verifiedThrough=CHECKED_THROUGH, groups=[g for g, _ in GROUPS], articles=articles)
    (REFERENCE / "fines.json").write_text(json.dumps(data, ensure_ascii=False, indent=1) + "\n", encoding="utf-8", newline="\n")
    print("статей", len(articles), "составов", sum(len(a["rules"]) for a in articles))
    if "--print" in sys.argv:
        for article in articles:
            for rule in article["rules"]:
                print(f"{article['number']}/{rule.get('part', '')}\t{rule['condition'][:170]}\t=> {rule['sanction']}")


if __name__ == "__main__":
    main()

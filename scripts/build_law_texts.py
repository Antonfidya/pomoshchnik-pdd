#!/usr/bin/env python3
"""Builds the offline law books from the public statute text at consultant.ru.

    python scripts/build_law_texts.py --cache <dir> [--offline]

Statute text is copied verbatim; editorial blocks of the site are dropped.
Raw pages are cached, so a second run does not touch the network.
"""
import argparse
import datetime
import json
import pathlib
import re
import subprocess
import sys
import tempfile
import time
from html.parser import HTMLParser

ROOT = pathlib.Path(__file__).resolve().parent.parent
REFERENCE = ROOT / "app/src/main/assets/reference"
SITE = "https://www.consultant.ru/document/"
PDD = SITE + "cons_doc_LAW_2709/"
KOAP = SITE + "cons_doc_LAW_34661/"
OSAGO = SITE + "cons_doc_LAW_36528/"
# Articles a driver needs; the rest regulates insurers.
OSAGO_ARTICLES = "1 4 6 7 10 11 11.1 12 12.1 14 14.1 15 16.1 18".split()
# Places where the official text at pravo.gov.ru differs from the site's copy.
CORRECTIONS = {"23.4": ("спереди и сзади более", "спереди или сзади более")}
SOURCE = "КонсультантПлюс, www.consultant.ru"
SECTIONS = 26
FAULT_GROUPS = 10

VOID = {"br", "img", "hr", "input", "meta", "link", "wbr", "source", "area", "col"}
SKIPPED = {"document__edit", "document__insert"}
POINT = re.compile(r"^(\d+)\.(\d+(?:\(\d+\))?(?:\.\d+(?:\(\d+\))?)*)\.?(?=\s|$)")
EXCLUDED = re.compile(r"^(?:[\d.()]+\s*)?(?:абзац\s+)?(?:исключен[аоы]?|утратил[аи]? силу)\b.{0,60}Постановлени", re.I)
LEFTOVERS = re.compile(
    r"КонсультантПлюс|см\.\s+текст|предыдущ\w+ редакц|\(в ред\.|\((?:часть|п\.|пункт|абзац)[^()]*введен"
    r"|полный текст|&[a-z]+;|<(?!\*)\/?[a-zA-Z!]", re.I)


class Page(HTMLParser):
    """Paragraphs of the statute block; `edit` and `insert` blocks are the site's notes.

    Centered lines repeat the heading or name a group of points, so they are kept apart.
    """

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.depth = 0
        self.skip_at = None
        self.buffer = []
        self.paragraphs = []
        self.heading = []
        self.in_heading = 0
        self.centered = []
        self.center = False

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        classes = (attrs.get("class") or "").split()
        if not self.depth:
            if tag == "div" and "document-page__content" in classes:
                self.depth = 1
            return
        if tag in VOID:
            if tag == "br":
                self.buffer.append(" ")
            return
        self.depth += 1
        if self.skip_at is None and SKIPPED.intersection(classes):
            self.skip_at = self.depth
        if tag == "h1":
            self.flush()
            self.in_heading += 1
        if tag in ("p", "tr", "li"):
            self.flush()
            self.center = "align_center" in classes

    def handle_endtag(self, tag):
        if not self.depth or tag in VOID:
            return
        if tag in ("td", "th"):
            self.buffer.append(" ")
        if tag in ("p", "tr", "li"):
            self.flush()
        if tag == "h1":
            self.flush()
            self.in_heading -= 1
        if self.skip_at == self.depth:
            self.skip_at = None
        self.depth -= 1

    def handle_data(self, data):
        if self.depth and self.skip_at is None:
            self.buffer.append(data)

    def flush(self):
        text = clean("".join(self.buffer))
        self.buffer = []
        if text:
            target = self.heading if self.in_heading else self.centered if self.center else self.paragraphs
            target.append(text)
        self.center = False


def clean(text):
    return re.sub(r"\s+", " ", text.replace("\xa0", " ")).strip()


def fetch(url, cache, offline, marker="document-page__content"):
    name = "-".join(url.rstrip("/").split("/")[-2:]) + ".html"
    path = cache / name
    if not path.exists():
        if offline:
            sys.exit(f"Нет в кеше: {url}")
        temporary = cache / (name + ".part")
        for attempt in range(1, 13):
            time.sleep(1)
            done = subprocess.run(
                ["curl", "-sS", "--max-time", "8", "-o", str(temporary), "-w", "%{http_code}", url],
                capture_output=True, text=True)
            status = done.stdout.strip()
            if done.returncode == 0 and status == "200":
                break
            if status in ("401", "403", "429"):
                sys.exit(f"Сайт отказал ({status}): {url}")
            print(f"повтор {attempt}: {url} ({status} {done.stderr.strip()})", flush=True)
        else:
            sys.exit(f"Не удалось получить: {url}")
        body = temporary.read_text(encoding="utf-8")
        if marker not in body:
            sys.exit(f"Нет текста документа (капча или отказ?): {url}, файл {temporary}")
        temporary.replace(path)
        print("получено", url, flush=True)
    return path.read_text(encoding="utf-8")


def parse(url, cache, offline):
    html = fetch(url, cache, offline)
    page = Page()
    page.feed(html)
    page.close()
    page.flush()
    edition = re.search(r"N (?:1090|195-ФЗ|40-ФЗ)\s*\(ред\. от (\d\d\.\d\d\.\d{4})[,)]", html)
    page.edition = edition.group(1) if edition else None
    if page.centered:
        print("вне текста пунктов:", url.rstrip("/").split("/")[-1][:8], " / ".join(page.centered))
    return page


def body_lines(paragraphs):
    """Drops footnote rules and the notices that a paragraph was removed."""
    return [line for line in paragraphs
            if not re.fullmatch(r"-{5,}", line)
            and not line.startswith("<*> Сноска исключена")
            and not re.match(r"(?i)абзац(?:ы)? (?:\S+ )?(?:исключен|утратил)", line)]


# The only footnote with a second paragraph: point 2.1.1, electronic documents.
NOTE_PARAGRAPHS = ("<*>", "Предъявление в многофункциональном сервисе обмена информацией")


def notes_last(lines):
    """The source prints a footnote in the middle of a point, where it hides the list it interrupts."""
    return ([x for x in lines if not x.startswith(NOTE_PARAGRAPHS)]
            + [x for x in lines if x.startswith(NOTE_PARAGRAPHS)])


def edition_text(editions):
    known = sorted({e for e in editions if e}, key=lambda d: d.split(".")[::-1])
    missing = sum(1 for e in editions if not e)
    if not known:
        return "редакция на страницах источника не указана"
    text = "ред. от " + ", ".join(known)
    return text + (f" (на {missing} страницах редакция не указана)" if missing else "")


def build_pdd(cache, offline):
    contents = fetch(PDD, cache, offline)
    links = []
    for href, label in re.findall(r'<a [^>]*href="(/document/cons_doc_LAW_2709/[0-9a-f]+/)"[^>]*>(.*?)</a>',
                                  contents, re.S):
        links.append(("https://www.consultant.ru" + href, clean(re.sub(r"<[^>]+>", "", label))))

    sections = {}
    for url, label in links:
        match = re.match(r"(\d+)\. ", label)
        # The Rules come first in the contents; later documents restart the numbering.
        if match and int(match.group(1)) == len(sections) + 1 and len(sections) < SECTIONS:
            sections[int(match.group(1))] = (url, label)
    faults_at = next(i for i, (_, label) in enumerate(links) if label.startswith("Приложение. Перечень неисправностей"))
    faults = links[faults_at + 1:faults_at + 1 + FAULT_GROUPS]

    items, editions, excluded, problems = [], [], [], []
    for number, (url, label) in sorted(sections.items()):
        page = parse(url, cache, offline)
        editions.append(page.edition)
        heading = clean(" ".join(page.heading)).removeprefix("ПДД РФ, ")
        if not heading.startswith(f"{number}. "):
            problems.append(f"раздел {number}: заголовок «{heading}»")
        name = heading.split(". ", 1)[-1]
        current, lines = None, []

        def close():
            if current is None:
                return
            text = "\n".join(notes_last(lines))
            if EXCLUDED.match(lines[0]) and len(lines) == 1:
                excluded.append(current)
            else:
                if current in CORRECTIONS and CORRECTIONS[current][0] in text:
                    text = text.replace(*CORRECTIONS[current])
                items.append(dict(id=current, section=heading, title=f"Пункт {current}. {name}",
                                  text=text, url=url))

        for line in body_lines(page.paragraphs):
            match = POINT.match(line)
            if match and int(match.group(1)) == number:
                close()
                current, lines = f"{number}.{match.group(2)}", [line]
            elif current is None:
                problems.append(f"раздел {number}: текст до первого пункта: {line[:60]}")
            else:
                lines.append(line)
        close()

    for number, (url, label) in enumerate(faults, 1):
        page = parse(url, cache, offline)
        editions.append(page.edition)
        heading = clean(" ".join(page.heading)).removeprefix("ПДД РФ, ")
        if not heading.startswith(f"{number}. "):
            problems.append(f"перечень {number}: заголовок «{heading}»")
        items.append(dict(id=f"перечень-{number}", section="Перечень неисправностей",
                          title=f"Неисправности: {heading.split('. ', 1)[-1]}",
                          text="\n".join(body_lines(page.paragraphs)), url=url))

    if sorted(sections) != list(range(1, SECTIONS + 1)):
        problems.append(f"разделы: {sorted(sections)}")
    gaps = []
    for number in range(1, SECTIONS + 1):
        present = {int(re.match(r"\d+", i.split(".")[1]).group())
                   for i in [x["id"] for x in items] + excluded if i.startswith(f"{number}.")}
        if not present:
            problems.append(f"раздел {number}: нет пунктов")
            continue
        gaps += [f"{number}.{n}" for n in range(1, max(present) + 1) if n not in present]
    return items, editions, excluded, gaps, problems


def build_koap(cache, offline):
    items, editions, problems = [], [], []
    articles = [line.split("|") for line in (ROOT / "scripts/fine-articles.txt").read_text(encoding="utf-8").splitlines()
                if line.strip()]
    for article, _, _, page_hash in articles:
        url = f"{KOAP}{page_hash}/"
        page = parse(url, cache, offline)
        editions.append(page.edition)
        heading = clean(" ".join(page.heading))
        prefix = f"КоАП РФ Статья {article}. "
        if not heading.startswith(prefix):
            problems.append(f"статья {article}: заголовок «{heading}»")
        items.append(dict(id=article, section="КоАП РФ, глава 12", title=heading.removeprefix(prefix),
                          text="\n".join(body_lines(page.paragraphs)), url=url))
    if [i["id"] for i in items] != [a[0] for a in articles]:
        problems.append("не все статьи из fine-articles.txt")
    return items, editions, problems


def build_osago(cache, offline):
    contents = fetch(OSAGO, cache, offline, marker="cons_doc_LAW_36528/")
    pages = {}
    for page_hash, label in re.findall(r'cons_doc_LAW_36528/([0-9a-f]{40})/"[^>]*>\s*Статья ([\d.]+?)\. ', contents):
        pages.setdefault(label, page_hash)
    items, editions, problems = [], [], []
    for article in OSAGO_ARTICLES:
        url = f"{OSAGO}{pages[article]}/"
        page = parse(url, cache, offline)
        editions.append(page.edition)
        heading = clean(" ".join(page.heading))
        found = re.search(rf"Статья {re.escape(article)}\. (.+)$", heading)
        if not found:
            problems.append(f"статья {article} ОСАГО: заголовок «{heading}»")
        items.append(dict(id=article, section="Закон об ОСАГО", title=found[1] if found else heading,
                          text="\n".join(body_lines(page.paragraphs)), url=url))
    return items, editions, problems


def validate(items, label):
    problems = []
    seen = set()
    for item in items:
        where = f"{label} {item['id']}"
        if item["id"] in seen:
            problems.append(f"{where}: повтор id")
        seen.add(item["id"])
        if not all(item[key].strip() for key in ("title", "section", "text", "url")):
            problems.append(f"{where}: пустое поле")
        found = LEFTOVERS.search(item["text"]) or LEFTOVERS.search(item["title"])
        if found:
            problems.append(f"{where}: остаток «{found.group()}»")
        if not re.search(r"(?:[.;:!?]|\.\)|\")$", item["text"].rstrip()):
            problems.append(f"{where}: обрыв «…{item['text'][-60:]}»")
    return problems


def write(name, document, edition, items):
    book = dict(document=document, edition=edition, retrievedOn=datetime.date.today().isoformat(),
                source=SOURCE, items=items)
    path = REFERENCE / name
    path.write_text(json.dumps(book, ensure_ascii=False, indent=1) + "\n", encoding="utf-8", newline="\n")
    print(f"{path.name}: {len(items)} записей, {edition}, {path.stat().st_size} байт")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", type=pathlib.Path,
                        default=pathlib.Path(tempfile.gettempdir()) / "p10-law-cache")
    parser.add_argument("--offline", action="store_true")
    options = parser.parse_args()
    options.cache.mkdir(parents=True, exist_ok=True)
    sys.stdout.reconfigure(encoding="utf-8")

    pdd, pdd_editions, excluded, gaps, problems = build_pdd(options.cache, options.offline)
    koap, koap_editions, koap_problems = build_koap(options.cache, options.offline)
    osago, osago_editions, osago_problems = build_osago(options.cache, options.offline)
    problems += koap_problems + osago_problems
    problems += validate(pdd, "ПДД") + validate(koap, "КоАП") + validate(osago, "ОСАГО")
    print("исключённые пункты:", ", ".join(excluded) or "нет")
    print("пропуски нумерации:", ", ".join(gaps) or "нет")
    for problem in problems:
        print("ПРОБЛЕМА:", problem)
    if problems or gaps:
        print("Проверьте замечания выше.")
    write("law-pdd.json", "ПДД РФ", edition_text(pdd_editions), pdd)
    write("law-koap-12.json", "КоАП РФ", edition_text(koap_editions), koap)
    write("law-osago.json", "Закон об ОСАГО", edition_text(osago_editions), osago)
    sys.exit(1 if problems else 0)


if __name__ == "__main__":
    main()

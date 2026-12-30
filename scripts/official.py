"""Reads statute texts from the official portal pravo.gov.ru (it answers over plain http only)."""
import html.parser
import pathlib
import re
import subprocess

PDD = "http://pravo.gov.ru/proxy/ips/?doc_itself=&nd=102026836&fulltext=1"
KOAP = "http://pravo.gov.ru/proxy/ips/?savertf=&nd=102074277&page=all"

# Editor's marks such as «(В редакции Постановления …)», «(Дополнение пунктом …)».
MARK = re.compile(
    r"\s*\((?:В редакции|В ред|Дополнение|Дополнен|Исключен|Утратил|Позиция|Пункт|Раздел|Абзац|Наименование|Нумерация|Сноска"
    r"|Знак|Действ|Вступ|С учетом)[^()]*(?:\([^()]*\)[^()]*)*\)")
BLOCKS = {"p", "tr", "div", "td", "br"}
HIDDEN = {"style", "script", "title", "xml", "head"}


class _Page(html.parser.HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.lines, self.buffer, self.hidden = [], "", 0

    def handle_starttag(self, tag, attrs):
        self.hidden += tag in HIDDEN
        if tag in BLOCKS:
            self.flush()

    def handle_endtag(self, tag):
        self.hidden = max(0, self.hidden - (tag in HIDDEN))
        if tag in BLOCKS:
            self.flush()

    def handle_data(self, data):
        if not self.hidden:
            self.buffer += data

    def flush(self):
        line = " ".join(self.buffer.replace("\xa0", " ").split())
        self.buffer = ""
        if line:
            self.lines.append(line)


def paragraphs(url, path):
    """Paragraphs of an official page, saved in `path` so that a second run stays offline."""
    path = pathlib.Path(path)
    if not path.exists():
        path.parent.mkdir(parents=True, exist_ok=True)
        part = path.with_suffix(".part")
        subprocess.run(["curl", "-sSf", "--retry", "3", "--max-time", "120", "-o", str(part), url], check=True)
        part.replace(path)
    raw = path.read_bytes()
    if raw[:200].lower().lstrip().startswith(b"mime"):
        import email
        parts = [p for p in email.message_from_bytes(raw).walk() if p.get_content_type() == "text/html"]
        raw = parts[0].get_payload(decode=True)
    page = _Page()
    page.feed(raw.decode("utf-8" if b"utf-8" in raw[:2000].lower() else "cp1251", "replace"))
    page.close()
    page.flush()
    return page.lines


def unmarked(line):
    return MARK.sub(" ", line).strip()

"""Rebuild the offline page search index from the bundled Appendix 1.

Run from any directory with Python 3 and PyMuPDF 1.26.7 available:
    python scripts/build_sign_appendix_index.py
"""

import json
import re
from pathlib import Path

import fitz


REFERENCE_DIR = Path(__file__).resolve().parents[1] / "app/src/main/assets/reference"
SOURCE = REFERENCE_DIR / "appendix-road-signs-2025-07.pdf"
OUTPUT = Path(__file__).resolve().parent / "signs-appendix-index.json"
FIRST_PAGE = 51
LAST_PAGE = 120

CATEGORY = re.compile(r"^([1-8])\. (.+ знаки|Знаки .+)$")
PAGE_HEADER = re.compile(r"Страница (\d+)")
RUNNING_TEXT = (
    "О правилах дорожного движения (с изменениями на 16 июля 2025 года)",
    "Постановление Совета Министров - Правительства Российской Федерации от 23.10.1993 N 1090",
    'Внимание! Документ с изменениями и дополнениями (новая редакция). '
    'О последующих изменениях см. ярлык "Оперативная информация"',
    "ИС «Кодекс: 6 поколение» Интранет",
)
NUMBER = r"[1-8]\.\d+(?:\.\d+)*"
LABEL_LIST = rf"{NUMBER}[.*]?(?:\s*[,–-]\s*{NUMBER}[.*]?)*"
TITLE = re.compile(rf'(?:^|["»],\s*)({LABEL_LIST})\s*["«]')
CAPTIONS = re.compile(rf"{NUMBER}[.*]?(?:\s+{NUMBER}[.*]?)*")
KODEKS_LINK = re.compile(r"kodeks://link/d\?nd=\d+&mark=[A-Z0-9]+\s+[A-Z0-9]+")


def build_index():
    pages = []
    categories = []
    with fitz.open(SOURCE) as document:
        if len(document) != LAST_PAGE - FIRST_PAGE + 1:
            raise ValueError(f"Unexpected number of pages in {SOURCE.name}: {len(document)}")

        for page_number, page in enumerate(document, FIRST_PAGE):
            lines = [line.strip() for line in page.get_text().splitlines() if line.strip()]
            if page_number == FIRST_PAGE:
                # The upper crop includes the end of the preceding section.
                lines = lines[lines.index("Приложение 1"):]
            elif f"Страница {page_number}" not in lines:
                raise ValueError(f"Missing original page label for {page_number}")

            body = []
            numbers = {}
            for line in lines:
                if PAGE_HEADER.fullmatch(line) or line in RUNNING_TEXT or set(line) == {"_"}:
                    continue
                if line == "Приложение 2":
                    break

                category = CATEGORY.fullmatch(line)
                if category:
                    categories.append(category[1])
                    heading = category[2]

                # Keep named sign headings and standalone picture labels as priority
                # hits. A range contributes only endpoints actually printed there.
                labels = [match[1] for match in TITLE.finditer(line)]
                if CAPTIONS.fullmatch(line):
                    labels.append(line)
                for label in labels:
                    for number in re.findall(NUMBER, label):
                        numbers[number] = None
                body.append(line)

            page_text = KODEKS_LINK.sub(" ", "\n".join(body))
            pages.append({
                "page": page_number,
                "heading": heading,
                "numbers": list(numbers),
                "text": " ".join(page_text.split()),
            })

    if categories != list("12345678") or any(not page["text"] for page in pages):
        raise ValueError("The PDF does not contain all eight categories and all page texts")
    return pages


if __name__ == "__main__":
    content = json.dumps(build_index(), ensure_ascii=False, indent=2)
    OUTPUT.write_bytes(f"{content}\n".encode("utf-8"))

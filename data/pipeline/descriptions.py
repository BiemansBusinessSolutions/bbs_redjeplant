"""The descriptions of the plants (data/curated/descriptions.tsv): one row per plant and language, strictly parsed."""
from __future__ import annotations

import csv
import re
from dataclasses import dataclass
from pathlib import Path

from data.pipeline.curated import LANGUAGES, LoadError, Plant

# In the order in which the apps show them.
SECTIONS = ("about", "looks", "origin", "wild", "name")
HEADER = ["scientific_name", "lang", *SECTIONS]
MAX_LENGTH = 320  # of one section; longer does not fit the plant page on a phone
QUOTES = {"nl": "‘’", "en": "‘’", "fr": "«»", "de": "„“"}
STRAY = re.compile(r"[<>*_#`|\"\x00-\x1f]|  ")  # markup or a typo: the texts are plain text
# Toxicity is on the info card, once per plant, with its source.
TOXICITY = re.compile(r"\b(giftig\w*|poison\w*|toxi\w*|venimeu\w*|vénéneu\w*|vergift\w*)\b", re.IGNORECASE)


@dataclass(frozen=True)
class Description:
    scientific_name: str
    lang: str
    texts: tuple[str, ...]  # one per section
    line: int = 0


def load(path: Path) -> list[Description]:
    with open(path, encoding="utf-8", newline="") as f:
        reader = csv.reader(f, delimiter="\t", quoting=csv.QUOTE_NONE)
        if next(reader, None) != HEADER:
            raise LoadError(f"{path}: header must be: {' '.join(HEADER)}")
        rows = []
        for n, row in enumerate(reader, start=2):
            if len(row) != len(HEADER):
                raise LoadError(f"{path.name} line {n}: expected {len(HEADER)} columns, got {len(row)}")
            if row[1] not in LANGUAGES:
                raise LoadError(f"{path.name} line {n}: lang must be one of {', '.join(LANGUAGES)} ({row[1]!r})")
            rows.append(Description(row[0], row[1], tuple(row[2:]), n))
        return rows


def check(descriptions: list[Description], plants: list[Plant]) -> list[str]:
    """Every plant has one description in every language, and the texts are clean."""
    errors = []
    wanted = [(p.scientific_name, lang) for p in plants for lang in LANGUAGES]
    found = [(d.scientific_name, d.lang) for d in descriptions]
    seen, known = set(), set(wanted)
    for d, key in zip(descriptions, found):
        where = f"descriptions.tsv line {d.line} {d.scientific_name} ({d.lang})"
        if key not in known:
            errors.append(f"{where}: not a curated plant")
        if key in seen:
            errors.append(f"{where}: described twice")
        seen.add(key)
        errors += [f"{where}: {section}: {e}" for section, text in zip(SECTIONS, d.texts) for e in _text(text, d.lang)]
    errors += [f"descriptions.tsv: {name} has no description ({lang})" for name, lang in wanted if (name, lang) not in seen]
    if not errors and found != wanted:
        errors.append("descriptions.tsv: keep the order of plants.tsv, and nl, en, fr, de within a plant")
    return errors


def _text(text: str, lang: str) -> list[str]:
    if not text or text != text.strip():
        return ["is empty or has spaces around it"]
    errors = []
    if len(text) > MAX_LENGTH:
        errors.append(f"is longer than {MAX_LENGTH} characters")
    if not text.endswith((".", "?", "!")):
        errors.append("must end with a full stop")
    if m := STRAY.search(text):
        errors.append(f"has a character that does not belong in plain text ({m[0]!r})")
    if m := TOXICITY.search(text):
        errors.append(f"{m[0]!r}: toxicity belongs on the info card only")
    opening, closing = QUOTES[lang]
    # An apostrophe is the same character as a closing quote in Dutch and English, so there may be more of those.
    if text.count(opening) > text.count(closing) or (lang in ("fr", "de") and text.count(opening) != text.count(closing)):
        errors.append("has a quotation mark without its partner")
    if lang == "fr" and re.search(r"[^\u00a0][?!:;»]|«[^\u00a0]", text):
        errors.append("needs a no-break space before ? ! : ; » and after «")
    return errors

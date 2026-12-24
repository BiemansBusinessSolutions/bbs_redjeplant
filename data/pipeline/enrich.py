"""Resolves every curated scientific name against Wikidata (CC0) and GBIF (CC BY 4.0).

Answers are cached in data/sources/*.json (committed), so builds are offline and reproducible.
Usage: python -m data.pipeline.enrich [--refresh]
"""
from __future__ import annotations

import datetime
import json
import sys
import time
import urllib.parse
import urllib.request
from pathlib import Path

from data.pipeline.curated import LANGUAGES, load

ROOT = Path(__file__).resolve().parents[2]
SOURCES = ROOT / "data/sources"
USER_AGENT = "redjeplant-data-pipeline/1.0 (https://github.com/BiemansBusinessSolutions/bbs_redjeplant)"
QUERY = """SELECT ?t ?name {variables} WHERE {{
  VALUES ?name {{ {names} }}
  ?t wdt:P225 ?name; wdt:P31 wd:Q16521.
  {labels}
}}"""


def parse_wikidata(response: dict) -> dict:
    found: dict[str, dict] = {}
    for b in response["results"]["bindings"]:
        name = b["name"]["value"]
        qid = b["t"]["value"].rsplit("/", 1)[1]
        entry = found.setdefault(name, {"qids": [], "labels": {}})
        if qid not in entry["qids"]:
            entry["qids"].append(qid)
        for lang in LANGUAGES:
            if lang in b:
                entry["labels"].setdefault(lang, b[lang]["value"])
    result = {}
    for name, entry in found.items():
        if len(entry["qids"]) == 1:
            result[name] = {"qid": entry["qids"][0], "labels": entry["labels"]}
        else:
            result[name] = {"ambiguous": sorted(entry["qids"])}
    return result


def parse_gbif(response: dict) -> dict | None:
    if response.get("matchType") != "EXACT" or response.get("kingdom") != "Plantae":
        return None
    return {"key": response["usageKey"], "status": response["status"], "family": response.get("family"),
            "canonical": response.get("canonicalName")}


def gbif_match_url(name: str) -> str:
    """Strict match in the plant kingdom: without it, genus homonyms (Dahlia, Fuchsia) match nothing."""
    return "https://api.gbif.org/v1/species/match?" + urllib.parse.urlencode(
        {"name": name, "strict": "true", "kingdom": "Plantae"})


def merge(old: dict, new: dict, today: str) -> dict:
    """New answers win; retrieved_on only moves when the answer itself changed."""
    merged = dict(old)
    for name, value in new.items():
        previous = old.get(name, {})
        unchanged = {k: v for k, v in previous.items() if k != "retrieved_on"} == value
        merged[name] = dict(value, retrieved_on=previous["retrieved_on"] if unchanged else today)
    return dict(sorted(merged.items()))


def _get(url: str) -> dict:
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "application/json"})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(request, timeout=60) as r:
                return json.load(r)
        except Exception:
            if attempt == 3:
                raise
            time.sleep(2 ** attempt)
    raise AssertionError("unreachable")


def _read(path: Path, licence: str, source: str) -> dict:
    if path.exists():
        return json.loads(path.read_text(encoding="utf-8"))
    return {"source": source, "licence": licence, "taxa": {}}


def _write(path: Path, data: dict) -> None:
    path.write_text(json.dumps(data, ensure_ascii=False, indent=1) + "\n", encoding="utf-8", newline="\n")


def main(argv: list[str]) -> int:
    refresh = "--refresh" in argv
    today = datetime.date.today().isoformat()
    names = sorted({p.scientific_name for p in load(ROOT / "data/curated/plants.tsv")})
    wd_path, gbif_path = SOURCES / "wikidata.json", SOURCES / "gbif.json"
    wd = _read(wd_path, "CC0-1.0", "https://www.wikidata.org/")
    gb = _read(gbif_path, "CC-BY-4.0", "https://www.gbif.org/ (GBIF Backbone Taxonomy)")

    todo = names if refresh else [n for n in names if n not in wd["taxa"]]
    found: dict = {}
    for i in range(0, len(todo), 50):
        batch = todo[i:i + 50]
        query = QUERY.format(
            names=" ".join(json.dumps(n) for n in batch), variables=" ".join(f"?{lang}" for lang in LANGUAGES),
            labels=" ".join(f'OPTIONAL {{ ?t rdfs:label ?{lang} FILTER(lang(?{lang}) = "{lang}") }}' for lang in LANGUAGES))
        found.update(parse_wikidata(_get("https://query.wikidata.org/sparql?" + urllib.parse.urlencode({"query": query}))))
        time.sleep(1)
    wd["taxa"] = merge(wd["taxa"], {n: found.get(n, {"missing": True}) for n in todo}, today)

    todo = names if refresh else [n for n in names if n not in gb["taxa"]]
    answers = {}
    for n in todo:
        parsed = parse_gbif(_get(gbif_match_url(n)))
        answers[n] = parsed or {"missing": True}
        time.sleep(0.1)
    gb["taxa"] = merge(gb["taxa"], answers, today)

    _write(wd_path, wd)
    _write(gbif_path, gb)
    problems = [f"wikidata: {n}: {wd['taxa'][n]}" for n in names if "qid" not in wd["taxa"][n]]
    problems += [f"gbif: {n}: not found" for n in names if "key" not in gb["taxa"][n]]
    for p in problems:
        print(p)
    print(f"{len(names)} names, {len(problems)} unresolved")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

"""Independent automated check of the curated data (charter §8.4).

The rules in data/rules/ encode well-established facts. A profile that contradicts them fails CI.
Toxicity: `none` is accepted only for genera the rules list as safe, with a source; a genus listed
as toxic or mild must be marked at least that severe (and not `unknown`).
"""
from __future__ import annotations

import sys
import tomllib
from collections import Counter
from dataclasses import dataclass
from pathlib import Path

from data.pipeline.curated import LANGUAGES, Plant, load

SEVERITY = {"none": 0, "mild": 1, "toxic": 2}
MAX_LOW_CONFIDENCE = 0.15


@dataclass(frozen=True)
class Rules:
    toxicity: dict  # genus or full species name -> {"pets": level, "children": level, "source": str}
    care: dict  # "family:X" or "genus:X" -> {field: [allowed values]}

    @staticmethod
    def load(directory: Path) -> "Rules":
        tox = tomllib.loads((directory / "toxicity.toml").read_text(encoding="utf-8"))
        care = tomllib.loads((directory / "care.toml").read_text(encoding="utf-8"))
        return Rules(toxicity={**tox.get("genus", {}), **tox.get("species", {})}, care=care.get("rule", {}))


def check(plants: list[Plant], rules: Rules) -> list[str]:
    errors: list[str] = []
    for p in plants:
        where = f"line {p.line} {p.scientific_name}"
        errors += [f"{where}: {e}" for e in _toxicity(p, rules)]
        for key in (f"family:{p.family}", f"genus:{p.genus}"):
            for field, allowed in rules.care.get(key, {}).items():
                if field == "source":
                    continue
                if getattr(p, field) not in allowed:
                    errors.append(f"{where}: {field}={getattr(p, field)} contradicts {key} (allowed: {', '.join(allowed)})")
        if p.temp_min_c >= p.temp_max_c:
            errors.append(f"{where}: temp_min_c must be below temp_max_c")
        if p.category == "indoor" and p.hardiness == "hardy":
            errors.append(f"{where}: an indoor-only plant cannot be hardy outdoors; use category both")
    for name, n in Counter(p.scientific_name for p in plants).items():
        if n > 1:
            errors.append(f"duplicate scientific_name: {name}")
    for lang in LANGUAGES:
        for name, n in Counter(p.names(lang)[0].casefold() for p in plants).items():
            if n > 1:
                errors.append(f"duplicate primary name ({lang}): {name}")
    low = sum(p.confidence == "low" for p in plants)
    if plants and low / len(plants) > MAX_LOW_CONFIDENCE:
        errors.append(f"too many low confidence profiles: {low} of {len(plants)}")
    return errors


def _toxicity(p: Plant, rules: Rules) -> list[str]:
    rule = rules.toxicity.get(p.scientific_name) or rules.toxicity.get(p.genus)  # a species rule replaces its genus's
    errors = []
    for who in ("pets", "children"):
        value = getattr(p, f"toxicity_{who}")
        expected = rule.get(who) if rule else None
        if value == "none" and expected != "none":
            errors.append(f"toxicity_{who}=none is only allowed when well established (add a sourced safe rule for {p.genus})")
        if expected in ("mild", "toxic") and (value == "unknown" or SEVERITY.get(value, 0) < SEVERITY[expected]):
            errors.append(f"toxicity_{who}={value} but {p.genus} is known to be {expected} ({rule.get('source')})")
    return errors


def main() -> int:
    root = Path(__file__).resolve().parents[2]
    plants = load(root / "data/curated/plants.tsv")
    errors = check(plants, Rules.load(root / "data/rules"))
    from data.pipeline import descriptions
    errors += descriptions.check(descriptions.load(root / "data/curated/descriptions.tsv"), plants)
    # Reference photos: allowed licence, attribution, and a cached candidate for a curated plant.
    from data.pipeline import images
    try:
        chosen = images.load_chosen()
        cache = images.read_cache()
        errors += images.check(chosen, plants, cache) + images.check_gallery(images.load_gallery(), chosen, plants, cache)
    except images.ImageError as e:
        chosen = []
        errors.append(str(e))
    for e in errors:
        print(e)
    print(f"{len(plants)} plants, {sum(c.has_photo for c in chosen)} photos, {len(errors)} problems")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())

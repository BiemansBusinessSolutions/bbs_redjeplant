"""The curated plant list: one TSV row per plant (data/curated/plants.tsv), strictly parsed."""
from __future__ import annotations

import csv
import re
from dataclasses import dataclass
from pathlib import Path

HEADER = [
    "scientific_name", "family", "category", "name_nl", "name_en", "water_need", "soil_moisture", "light",
    "temp_min_c", "temp_max_c", "humidity", "repot_interval_months", "fertilize_weeks", "toxicity_pets",
    "toxicity_children", "hardiness", "difficulty", "confidence", "synonyms_la", "plant_group", "leaf_cycle",
    "gender_fr", "name_fr", "gender_de", "name_de",
]

# The languages of the apps. Every plant has names in all of them, every text of the plant check too.
LANGUAGES = ("nl", "en", "fr", "de")

ENUMS = {
    "category": ("indoor", "outdoor", "both"),
    "water_need": ("low", "medium", "high"),
    "soil_moisture": ("dry_between", "slightly_moist", "moist"),
    "light": ("full_sun", "bright_indirect", "partial_shade", "shade"),
    "humidity": ("low", "medium", "high"),
    "toxicity_pets": ("none", "mild", "toxic", "unknown"),
    "toxicity_children": ("none", "mild", "toxic", "unknown"),
    "hardiness": ("hardy", "half_hardy", "tender"),
    "difficulty": ("easy", "medium", "hard"),
    "confidence": ("high", "medium", "low"),
    # Plants that get into trouble the same way; data/rules/checks.toml builds on it.
    "plant_group": (
        "acid_lover", "aroid", "bedding", "bromeliad", "bulb", "cactus", "conifer", "deciduous_woody", "dracaena",
        "evergreen_woody", "fern", "ficus", "flowering_pot", "grass", "herb", "jungle_cactus", "leafy",
        "mediterranean", "orchid", "palm", "perennial", "prayer_plant", "storage", "succulent", "vegetable"),
    # What the leaves do in a normal year in the Netherlands and Belgium. dies_back: gone above ground in winter.
    # summer_rest: gone after flowering in spring. annual: grown for one season, or dies after flowering.
    "leaf_cycle": ("evergreen", "loses_leaves", "dies_back", "annual", "summer_rest"),
    # Of the first name in that language: "ton pothos", "ta misère"; "dein Efeu", "deine Monstera".
    "gender_fr": ("m", "f"),
    "gender_de": ("m", "f", "n"),
}

# Genus, optionally "× " for hybrids, up to two lowercase epithets. Cultivars belong in names, not here.
SCIENTIFIC = re.compile(r"[A-Z][a-z]+(?: (?:× )?[a-z][a-z-]+){0,2}\Z")
FAMILY = re.compile(r"[A-Z][a-z]+aceae\Z")


class LoadError(ValueError):
    pass


@dataclass(frozen=True)
class Plant:
    scientific_name: str
    family: str
    category: str
    names_nl: tuple[str, ...]
    names_en: tuple[str, ...]
    names_fr: tuple[str, ...]
    names_de: tuple[str, ...]
    gender_fr: str
    gender_de: str
    water_need: str
    soil_moisture: str
    light: str
    temp_min_c: int
    temp_max_c: int
    humidity: str
    repot_interval_months: int
    fertilize_weeks: int | None
    toxicity_pets: str
    toxicity_children: str
    hardiness: str
    difficulty: str
    confidence: str
    plant_group: str
    leaf_cycle: str
    synonyms_la: tuple[str, ...] = ()  # former scientific names people still use (Sansevieria trifasciata)
    line: int = 0

    def names(self, lang: str) -> tuple[str, ...]:
        return getattr(self, f"names_{lang}")

    @property
    def genus(self) -> str:
        return self.scientific_name.split(" ")[0]


def load(path: Path) -> list[Plant]:
    with open(path, encoding="utf-8", newline="") as f:
        reader = csv.reader(f, delimiter="\t", quoting=csv.QUOTE_NONE)
        header = next(reader, None)
        if header != HEADER:
            raise LoadError(f"{path}: header must be: {' '.join(HEADER)}")
        return [_row(dict(zip(HEADER, row)), n, len(row)) for n, row in enumerate(reader, start=2) if row]


def _row(r: dict[str, str], line: int, width: int) -> Plant:
    def fail(field: str, why: str) -> LoadError:
        return LoadError(f"line {line}: {field}: {why} ({r.get(field)!r})")

    if width != len(HEADER):
        raise LoadError(f"line {line}: expected {len(HEADER)} columns, got {width}")
    if not SCIENTIFIC.match(r["scientific_name"]):
        raise fail("scientific_name", "not a scientific name")
    if not FAMILY.match(r["family"]):
        raise fail("family", "not a plant family")
    for field, allowed in ENUMS.items():
        if r[field] not in allowed:
            raise fail(field, f"must be one of {', '.join(allowed)}")

    def names(field: str) -> tuple[str, ...]:
        parts = tuple(p.strip() for p in r[field].split("|"))
        if not r[field] or any(not p or p != p.strip() for p in parts):
            raise fail(field, "needs one or more non-empty names separated by |")
        return parts

    synonyms = tuple(r["synonyms_la"].split("|")) if r["synonyms_la"] else ()
    for name in synonyms:
        if not SCIENTIFIC.match(name) or name == r["scientific_name"]:
            raise fail("synonyms_la", f"not a former scientific name: {name!r}")

    def integer(field: str, low: int, high: int, optional: bool = False) -> int | None:
        if optional and r[field] == "":
            return None
        if not re.fullmatch(r"-?[0-9]+", r[field]) or not low <= int(r[field]) <= high:
            raise fail(field, f"must be an integer from {low} to {high}")
        return int(r[field])

    return Plant(
        scientific_name=r["scientific_name"], family=r["family"], category=r["category"],
        names_nl=names("name_nl"), names_en=names("name_en"),
        names_fr=names("name_fr"), names_de=names("name_de"), gender_fr=r["gender_fr"], gender_de=r["gender_de"],
        water_need=r["water_need"],
        soil_moisture=r["soil_moisture"], light=r["light"], temp_min_c=integer("temp_min_c", -40, 40),
        temp_max_c=integer("temp_max_c", 0, 50), humidity=r["humidity"],
        repot_interval_months=integer("repot_interval_months", 1, 120),
        fertilize_weeks=integer("fertilize_weeks", 1, 52, optional=True), toxicity_pets=r["toxicity_pets"],
        toxicity_children=r["toxicity_children"], hardiness=r["hardiness"], difficulty=r["difficulty"],
        confidence=r["confidence"], plant_group=r["plant_group"], leaf_cycle=r["leaf_cycle"],
        synonyms_la=synonyms, line=line,
    )

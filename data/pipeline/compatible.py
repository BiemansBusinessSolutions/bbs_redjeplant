"""Check that a new plant.db can replace the previous release in apps that are already installed.

Usage: python -m data.pipeline.compatible <new plant.db> <previous plant.db>

Plants of users point to species ids, and the recognition model in an app names plants by their scientific name. So every id
must stay, and after a new scientific name the former one must stay as a Latin synonym (synonyms_la in plants.tsv).
Apps only take data with a higher version than they have.
"""
from __future__ import annotations

import sqlite3
import sys
from contextlib import closing
from pathlib import Path


def problems(new: sqlite3.Connection, old: sqlite3.Connection) -> list[str]:
    found = []
    versions = [db.execute("SELECT value FROM db_meta WHERE key = 'data_version'").fetchone()[0] for db in (new, old)]
    if versions[0] <= versions[1]:
        found.append(f"data version {versions[0]} is not higher than {versions[1]}")
    ids = {i for (i,) in new.execute("SELECT id FROM species")}
    latin = set(new.execute("SELECT species_id, name FROM species_name WHERE lang = 'la'"))
    for sid, name in old.execute("SELECT id, scientific_name FROM species ORDER BY scientific_name"):
        if sid not in ids:
            found.append(f"{name}: its id {sid} is gone; pin it in data/curated/ids.toml")
        elif (sid, name) not in latin:
            found.append(f"{name}: was renamed; keep this name in synonyms_la")
    return found


def main(argv: list[str]) -> int:
    if len(argv) != 2:
        print(__doc__, file=sys.stderr)
        return 2
    with closing(sqlite3.connect(Path(argv[0]))) as new, closing(sqlite3.connect(Path(argv[1]))) as old:
        found = problems(new, old)
    print("\n".join(found) or "Installed apps can take this data.", file=sys.stderr if found else sys.stdout)
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))

"""Deterministic plant-DB identifiers (shared/ids/SPEC.md): UUIDv5 over a stable source key."""
import re
import uuid

NAMESPACE = uuid.UUID("897fbd33-025e-4924-985e-01cd29f47153")
_KEY = re.compile(r"(?:wikidata:Q[1-9][0-9]*|gbif:[1-9][0-9]*)\Z")


def species_id(source_key: str) -> str:
    """`wikidata:<QID>` (preferred) or `gbif:<taxonKey>` -> canonical lowercase UUIDv5."""
    if not _KEY.match(source_key):
        raise ValueError(f"not a stable source key: {source_key!r}")
    return str(uuid.uuid5(NAMESPACE, source_key))

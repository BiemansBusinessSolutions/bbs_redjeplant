import json
import unittest
from pathlib import Path

from data.pipeline.ids import species_id

ROOT = Path(__file__).resolve().parents[2]


class SpeciesIdTest(unittest.TestCase):
    def test_reproduces_shared_vectors(self):
        vectors = json.loads((ROOT / "shared/conformance/ids/uuidv5.json").read_text(encoding="utf-8"))
        for case in vectors["cases"]:
            self.assertEqual(case["uuid"], species_id(case["name"]), case["name"])

    def test_rejects_unknown_key_kinds(self):
        for bad in ["Q123", "wikidata:", "gbif:abc", "wikidata:Q12x", "other:1"]:
            with self.assertRaises(ValueError, msg=bad):
                species_id(bad)


if __name__ == "__main__":
    unittest.main()

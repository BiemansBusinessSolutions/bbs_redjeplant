import sqlite3
import tempfile
import unittest
from dataclasses import replace
from pathlib import Path

from data.pipeline.build import build
from data.pipeline.compatible import problems
from data.tests.test_build import GB, WD, plants


def release(items, version, wd=WD, gb=GB):
    out = Path(tempfile.mkdtemp())
    build(items, wd, gb, out, version)
    return sqlite3.connect(out / "plant.db")


class CompatibleTest(unittest.TestCase):
    def setUp(self):
        self.old = release(plants(), "2026.12.15")

    def test_the_same_plants_in_a_newer_version(self):
        self.assertEqual([], problems(release(plants(), "2026.12.16"), self.old))

    def test_the_version_must_be_higher(self):
        self.assertEqual(["data version 2026.12.15 is not higher than 2026.12.15"], problems(self.old, self.old))

    def test_a_plant_cannot_disappear(self):
        found = problems(release(plants()[:1], "2026.12.16"), self.old)
        self.assertEqual(1, len(found))
        self.assertIn("Echeveria elegans: its id", found[0])

    def test_a_renamed_plant_keeps_its_former_name(self):
        monstera, echeveria = plants()
        wd = {**WD, "Monstera nova": WD["Monstera deliciosa"]}
        gb = {**GB, "Monstera nova": GB["Monstera deliciosa"]}
        renamed = replace(monstera, scientific_name="Monstera nova")
        self.assertEqual(["Monstera deliciosa: was renamed; keep this name in synonyms_la"],
                         problems(release([renamed, echeveria], "2026.12.16", wd, gb), self.old))
        kept = replace(renamed, synonyms_la=("Monstera deliciosa",))
        self.assertEqual([], problems(release([kept, echeveria], "2026.12.16", wd, gb), self.old))


if __name__ == "__main__":
    unittest.main()

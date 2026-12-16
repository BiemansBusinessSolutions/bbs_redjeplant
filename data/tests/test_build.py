import json
import sqlite3
import tempfile
import unittest
from dataclasses import replace
from pathlib import Path

from data.pipeline.build import BuildError, build
from data.tests.test_curated import plant

WD = {"Monstera deliciosa": {"qid": "Q161077", "labels": {"nl": "gatenplant", "en": "Monstera deliciosa"}, "retrieved_on": "2026-12-15"},
      "Echeveria elegans": {"missing": True, "retrieved_on": "2026-12-15"}}
GB = {"Monstera deliciosa": {"key": 2868241, "status": "ACCEPTED", "family": "Araceae", "retrieved_on": "2026-12-15"},
      "Echeveria elegans": {"key": 3084018, "status": "ACCEPTED", "family": "Crassulaceae", "retrieved_on": "2026-12-15"}}


def plants():
    echeveria = plant(scientific_name="Echeveria elegans", family="Crassulaceae", names_nl=("Mexicaanse sneeuwbal", "Échevéria"),
                      names_en=("Mexican snowball", "Crème rosette"), toxicity_pets="none", toxicity_children="none",
                      synonyms_la=())
    return [plant(), echeveria]


def run(out=None, items=None, wd=WD, overrides=None):
    out = Path(out or tempfile.mkdtemp())
    manifest = build(items or plants(), wd, GB, out, "2026.12.15", overrides or {})
    return out, manifest, sqlite3.connect(out / "plant.db")


class BuildTest(unittest.TestCase):
    def test_builds_are_reproducible(self):
        _, a, _ = run()
        _, b, _ = run()
        self.assertEqual(a["sha384"], b["sha384"])
        self.assertEqual(96, len(a["sha384"]))

    def test_manifest_matches_the_file(self):
        out, manifest, _ = run()
        self.assertEqual(json.loads((out / "manifest.json").read_text(encoding="utf-8")), manifest)
        self.assertEqual((out / "plant.db").stat().st_size, manifest["size"])
        self.assertEqual(2, manifest["species_count"])
        self.assertEqual("2026.12.15", manifest["data_version"])

    def test_ids_prefer_wikidata_then_gbif(self):
        _, _, db = run()
        ids = dict(db.execute("SELECT scientific_name, id FROM species"))
        from data.pipeline.ids import species_id
        self.assertEqual(species_id("wikidata:Q161077"), ids["Monstera deliciosa"])
        self.assertEqual(species_id("gbif:3084018"), ids["Echeveria elegans"])

    def test_every_species_has_nl_en_la_names(self):
        _, _, db = run()
        rows = db.execute("SELECT s.scientific_name, n.lang FROM species s JOIN species_name n ON n.species_id = s.id WHERE n.is_primary = 1")
        langs = {}
        for name, lang in rows:
            langs.setdefault(name, set()).add(lang)
        self.assertEqual({"Monstera deliciosa": {"nl", "en", "la"}, "Echeveria elegans": {"nl", "en", "la"}}, langs)

    def test_former_scientific_names_are_secondary_latin_names(self):
        _, _, db = run()
        rows = db.execute("SELECT n.name, n.is_primary FROM species_name n JOIN species s ON s.id = n.species_id "
                          "WHERE s.scientific_name = 'Monstera deliciosa' AND n.lang = 'la' ORDER BY n.name").fetchall()
        self.assertEqual([("Monstera deliciosa", 1), ("Monstera pertusa", 0), ("Philodendron pertusum", 0)], rows)

    def test_wikidata_label_is_an_extra_name_unless_duplicate(self):
        _, _, db = run()
        nl = [n for (n,) in db.execute("SELECT name FROM species_name WHERE lang='nl' ORDER BY name")]
        self.assertIn("Gatenplant", nl)
        self.assertNotIn("gatenplant", nl)

    def test_search_finds_dutch_scientific_and_accentless(self):
        _, _, db = run()
        def find(q):
            return {n for (n,) in db.execute("SELECT s.scientific_name FROM fts_species f JOIN species s ON s.id = f.species_id WHERE fts_species MATCH ?", (q,))}
        self.assertEqual({"Monstera deliciosa"}, find("gatenplant"))
        self.assertEqual({"Monstera deliciosa"}, find("deliciosa"))
        self.assertEqual({"Echeveria elegans"}, find("echeveria"))
        self.assertEqual({"Echeveria elegans"}, find("sneeuwbal"))
        self.assertEqual({"Echeveria elegans"}, find("creme"))
        self.assertEqual({"Monstera deliciosa"}, find("pertusum"))

    def test_care_profile_and_provenance(self):
        _, _, db = run()
        self.assertEqual(2, db.execute("SELECT count(*) FROM care_profile").fetchone()[0])
        sources = {s for (s,) in db.execute("SELECT DISTINCT source FROM provenance")}
        self.assertEqual({"redjeplant-consensus", "wikidata", "gbif"}, sources)
        self.assertEqual([], db.execute("PRAGMA foreign_key_check").fetchall())

    def test_ambiguous_wikidata_fails_without_override(self):
        wd = dict(WD, **{"Monstera deliciosa": {"ambiguous": ["Q1", "Q161077"], "retrieved_on": "2026-12-15"}})
        with self.assertRaises(BuildError):
            run(wd=wd)

    def test_override_pins_the_id(self):
        from data.pipeline.ids import species_id
        wd = dict(WD, **{"Monstera deliciosa": {"ambiguous": ["Q1", "Q161077"], "retrieved_on": "2026-12-15"}})
        _, _, db = run(wd=wd, overrides={"Monstera deliciosa": "wikidata:Q161077"})
        row = db.execute("SELECT id, wikidata_qid FROM species WHERE scientific_name='Monstera deliciosa'").fetchone()
        self.assertEqual((species_id("wikidata:Q161077"), "Q161077"), row)

    def test_override_for_unknown_species_fails(self):
        with self.assertRaises(BuildError):
            run(overrides={"Nonexistent plant": "gbif:1"})

    def test_unresolvable_species_fails(self):
        lonely = replace(plants()[0], scientific_name="Monstera nonexistens", names_nl=("X",))
        with self.assertRaises(BuildError):
            run(items=[lonely])


if __name__ == "__main__":
    unittest.main()

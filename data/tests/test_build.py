import json
import sqlite3
import tempfile
import unittest
from dataclasses import replace
from pathlib import Path

from data.pipeline.build import CHECK_TEXTS, BuildError, build
from data.pipeline.curated import LANGUAGES
from data.tests.test_curated import plant

WD = {"Monstera deliciosa": {"qid": "Q161077", "labels": {"nl": "gatenplant", "en": "Monstera deliciosa"}, "retrieved_on": "2026-12-15"},
      "Echeveria elegans": {"missing": True, "retrieved_on": "2026-12-15"}}
GB = {"Monstera deliciosa": {"key": 2868241, "status": "ACCEPTED", "family": "Araceae", "retrieved_on": "2026-12-15"},
      "Echeveria elegans": {"key": 3084018, "status": "ACCEPTED", "family": "Crassulaceae", "retrieved_on": "2026-12-15"}}


def plants():
    echeveria = plant(scientific_name="Echeveria elegans", family="Crassulaceae", names_nl=("Mexicaanse sneeuwbal", "Échevéria"),
                      names_en=("Mexican snowball", "Crème rosette"),
                      names_fr=("Echeveria élégant",), names_de=("Schöne Echeverie",), toxicity_pets="none", toxicity_children="none",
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
        self.assertEqual({name: {*LANGUAGES, "la"} for name in ("Monstera deliciosa", "Echeveria elegans")}, langs)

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

    def test_plant_check_routes_can_be_walked(self):
        _, _, db = run()
        answers = {q: json.loads(a) for q, a in db.execute("SELECT id, answers FROM check_question")}
        rows = db.execute("""SELECT s.scientific_name, c.plant_group, c.place, r.season, r.symptom, n.body
            FROM species s JOIN species_check c ON c.species_id = s.id
            JOIN check_route r ON r.routes = c.routes JOIN check_node n ON n.id = r.node""").fetchall()
        self.assertEqual(2 * 3 * 9, len(rows))
        self.assertEqual({("aroid", "indoor")}, {(r[1], r[2]) for r in rows})
        body = next(json.loads(r[5]) for r in rows if r[0] == "Monstera deliciosa" and r[3:5] == ("growing", "drooping"))
        self.assertEqual("soil", body[0])
        self.assertEqual("unknown", answers["soil"][-1])
        self.assertEqual(len(answers["soil"]), len(body) - 1)
        for node in body[1:]:
            self.assertEqual(1, db.execute("SELECT count(*) FROM check_node WHERE id = ?", (node,)).fetchone()[0])

    def test_plant_check_texts_are_in_the_database(self):
        _, _, db = run()
        for lang in LANGUAGES:
            texts = json.loads((CHECK_TEXTS / f"checks.{lang}.json").read_text(encoding="utf-8"))
            self.assertEqual(texts, dict(db.execute("SELECT key, text FROM check_text WHERE lang = ?", (lang,))))

    def test_descriptions_and_their_provenance(self):
        from data.tests.test_descriptions import describe, everything
        out = Path(tempfile.mkdtemp())
        build(plants(), WD, GB, out, "2026.12.15", descriptions=everything())
        db = sqlite3.connect(out / "plant.db")
        self.assertEqual(4 * 5, db.execute("SELECT count(*) FROM species_text").fetchone()[0])
        self.assertEqual([("Een klimmer.",)], db.execute("SELECT text FROM species_text WHERE lang = 'nl' AND section = 'about'").fetchall())
        self.assertEqual([("redjeplant-descriptions", "CC-BY-NC-SA-4.0", "2026-12-15")], db.execute(
            "SELECT source, licence, retrieved_on FROM provenance WHERE field = 'description'").fetchall())
        with self.assertRaises(BuildError):
            build(plants(), WD, GB, out, "2026.12.15", descriptions=[describe(name="Ficus nowhere")])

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


    def test_reference_photo_row_and_provenance(self):
        from data.pipeline.images import Chosen
        from data.tests.test_images import CACHE
        out = Path(tempfile.mkdtemp())
        chosen = [Chosen("Monstera deliciosa", "inaturalist", 11, 1024, 768, "auto")]
        build(plants(), WD, GB, out, "2026.12.15", {}, chosen, CACHE)
        db = sqlite3.connect(out / "plant.db")
        row = db.execute("SELECT s.scientific_name, i.url_path, i.thumb_path, i.width, i.height, i.licence, i.attribution,"
                         " i.source_url, i.is_primary FROM species_image i JOIN species s ON s.id = i.species_id").fetchall()
        self.assertEqual([("Monstera deliciosa", "/data/plant-images/inat-11-d.webp", "/data/plant-images/inat-11-t.webp",
                           1024, 768, "CC-BY-4.0", "(c) A. Gardener, some rights reserved (CC BY)",
                           "https://www.inaturalist.org/photos/11", 1)], row)
        self.assertEqual([("inaturalist", "CC-BY-4.0")], db.execute(
            "SELECT source, licence FROM provenance WHERE field = 'image'").fetchall())

    def test_gallery_photos_come_after_the_reference_photo(self):
        from data.pipeline.images import Chosen, GalleryPhoto
        from data.tests.test_images import CACHE, PHOTO
        cache = {"Monstera deliciosa": dict(CACHE["Monstera deliciosa"], photos=[dict(PHOTO, id=i) for i in (11, 13, 12)])}
        out = Path(tempfile.mkdtemp())
        build(plants(), WD, GB, out, "2026.12.15", {}, [Chosen("Monstera deliciosa", "inaturalist", 11, 1024, 768, "auto")], cache,
              gallery=[GalleryPhoto("Monstera deliciosa", 13, "jpg", 768, 1024), GalleryPhoto("Monstera deliciosa", 12, "jpeg", 1024, 683)])
        db = sqlite3.connect(out / "plant.db")
        self.assertEqual([("/data/plant-images/inat-11-d.webp", "/data/plant-images/inat-11-t.webp", 1),
                          ("/data/gallery/inat-13-l.jpg", "/data/gallery/inat-13-m.jpg", 0),
                          ("/data/gallery/inat-12-l.jpeg", "/data/gallery/inat-12-m.jpeg", 0)],
                         db.execute("SELECT url_path, thumb_path, is_primary FROM species_image ORDER BY is_primary DESC, rowid").fetchall())

    def test_non_commercial_photo_fails_the_build(self):
        from data.pipeline.images import Chosen
        from data.tests.test_images import CACHE
        with self.assertRaises(BuildError):
            build(plants(), WD, GB, Path(tempfile.mkdtemp()), "2026.12.15", {},
                  [Chosen("Monstera deliciosa", "inaturalist", 12, 1024, 768, "auto")], CACHE)

    def test_manifest_pins_the_image_index(self):
        from data.pipeline.images import Chosen
        from data.tests.test_images import CACHE
        out = Path(tempfile.mkdtemp())
        index = out / "images.json"
        chosen = [Chosen("Monstera deliciosa", "inaturalist", 11, 1024, 768, "auto")]
        index.write_text(json.dumps({"files": {"inat-11-d.webp": {}, "inat-11-t.webp": {}}}), encoding="utf-8")
        manifest = build(plants(), WD, GB, out / "db", "2026.12.15", {}, chosen, CACHE, index)
        self.assertEqual({"file": "images.json", "count": 2, "size": index.stat().st_size},
                         {k: manifest["images"][k] for k in ("file", "count", "size")})
        self.assertEqual(96, len(manifest["images"]["sha384"]))
        index.write_text(json.dumps({"files": {"inat-11-d.webp": {}}}), encoding="utf-8")
        with self.assertRaises(BuildError):
            build(plants(), WD, GB, out / "db", "2026.12.15", {}, chosen, CACHE, index)


if __name__ == "__main__":
    unittest.main()

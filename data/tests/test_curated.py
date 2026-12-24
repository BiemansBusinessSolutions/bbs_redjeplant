import tempfile
import unittest
from dataclasses import replace
from pathlib import Path

from data.pipeline.curated import HEADER, LoadError, Plant, load
from data.pipeline.validate import Rules, check

GOOD = {
    "scientific_name": "Monstera deliciosa", "family": "Araceae", "category": "indoor",
    "name_nl": "Gatenplant|Monstera", "name_en": "Swiss cheese plant",
    "name_fr": "Monstera|Faux philodendron", "gender_fr": "m", "name_de": "Monstera", "gender_de": "f", "water_need": "medium",
    "soil_moisture": "dry_between", "light": "bright_indirect", "temp_min_c": "15", "temp_max_c": "30",
    "humidity": "medium", "repot_interval_months": "24", "fertilize_weeks": "4", "toxicity_pets": "toxic",
    "toxicity_children": "mild", "hardiness": "tender", "difficulty": "easy", "confidence": "high",
    "synonyms_la": "Monstera pertusa|Philodendron pertusum", "plant_group": "aroid", "leaf_cycle": "evergreen",
}


def write_tsv(rows):
    f = tempfile.NamedTemporaryFile("w", suffix=".tsv", delete=False, encoding="utf-8", newline="")
    f.write("\t".join(HEADER) + "\n")
    for row in rows:
        f.write("\t".join(row[h] for h in HEADER) + "\n")
    f.close()
    return Path(f.name)


def plant(**changes) -> Plant:
    return replace(load(write_tsv([GOOD]))[0], **changes)


RULES = Rules(
    toxicity={"Monstera": {"pets": "toxic", "children": "mild", "source": "test"},
              "Chlorophytum": {"pets": "none", "children": "none", "source": "test"}},
    care={"family:Cactaceae": {"water_need": ["low"], "soil_moisture": ["dry_between"]}},
)


class LoadTest(unittest.TestCase):
    def test_loads_a_valid_row(self):
        p = load(write_tsv([GOOD]))[0]
        self.assertEqual("Monstera deliciosa", p.scientific_name)
        self.assertEqual(("Gatenplant", "Monstera"), p.names_nl)
        self.assertEqual((("Monstera", "Faux philodendron"), "m"), (p.names("fr"), p.gender_fr))
        self.assertEqual(15, p.temp_min_c)
        self.assertEqual(4, p.fertilize_weeks)
        self.assertEqual("Monstera", p.genus)

    def test_loads_former_scientific_names(self):
        p = load(write_tsv([GOOD]))[0]
        self.assertEqual(("Monstera pertusa", "Philodendron pertusum"), p.synonyms_la)

    def test_synonyms_may_be_empty(self):
        self.assertEqual((), load(write_tsv([dict(GOOD, synonyms_la="")]))[0].synonyms_la)

    def test_rejects_a_synonym_that_is_not_a_scientific_name(self):
        with self.assertRaisesRegex(LoadError, r"line 2: synonyms_la"):
            load(write_tsv([dict(GOOD, synonyms_la="Monstera pertusa|swiss cheese")]))

    def test_empty_fertilize_is_none(self):
        self.assertIsNone(load(write_tsv([dict(GOOD, fertilize_weeks="")]))[0].fertilize_weeks)

    def test_rejects_bad_enum_with_line_number(self):
        with self.assertRaisesRegex(LoadError, r"line 2: light"):
            load(write_tsv([dict(GOOD, light="sunny")]))

    def test_rejects_an_unknown_group_or_leaf_cycle(self):
        for field in ("plant_group", "leaf_cycle"):
            with self.assertRaisesRegex(LoadError, f"line 2: {field}"):
                load(write_tsv([dict(GOOD, **{field: "sometimes"})]))

    def test_rejects_bad_scientific_name(self):
        for bad in ["monstera deliciosa", "Monstera  deliciosa", "Monstera Deliciosa", ""]:
            with self.assertRaises(LoadError, msg=bad):
                load(write_tsv([dict(GOOD, scientific_name=bad)]))

    def test_accepts_hybrids_and_genera(self):
        for ok in ["Phalaenopsis", "Pelargonium × hortorum", "Dracaena trifasciata", "Citrus × limon"]:
            load(write_tsv([dict(GOOD, scientific_name=ok)]))

    def test_rejects_wrong_header(self):
        path = write_tsv([GOOD])
        path.write_text(path.read_text(encoding="utf-8").replace("light", "lite", 1), encoding="utf-8")
        with self.assertRaisesRegex(LoadError, "header"):
            load(path)

    def test_rejects_empty_names(self):
        with self.assertRaises(LoadError):
            load(write_tsv([dict(GOOD, name_en="")]))
        with self.assertRaises(LoadError):
            load(write_tsv([dict(GOOD, name_nl="Gatenplant||x")]))


class CheckTest(unittest.TestCase):
    def test_valid_plant_passes(self):
        self.assertEqual([], check([plant()], RULES))

    def test_toxic_genus_marked_none_fails(self):
        errors = check([plant(toxicity_pets="none")], RULES)
        self.assertTrue(any("toxicity_pets" in e for e in errors), errors)

    def test_toxic_genus_marked_unknown_fails(self):
        self.assertTrue(check([plant(toxicity_pets="unknown")], RULES))

    def test_none_requires_a_known_safe_genus(self):
        errors = check([plant(scientific_name="Ficus elastica", toxicity_pets="none")], RULES)
        self.assertTrue(any("well established" in e for e in errors), errors)
        safe = plant(scientific_name="Chlorophytum comosum", family="Asparagaceae",
                     toxicity_pets="none", toxicity_children="none")
        self.assertEqual([], check([safe], RULES))

    def test_species_rule_replaces_the_genus_rule(self):
        rules = Rules(toxicity={**RULES.toxicity, "Monstera deliciosa": {"pets": "none", "source": "test"}}, care={})
        self.assertEqual([], check([plant(toxicity_pets="none", toxicity_children="unknown")], rules))
        other = plant(scientific_name="Monstera adansonii", toxicity_pets="none")
        self.assertTrue(check([other], rules))

    def test_family_care_constraint(self):
        cactus = plant(scientific_name="Echinopsis oxygona", family="Cactaceae", toxicity_pets="unknown",
                       toxicity_children="unknown", water_need="high")
        errors = check([cactus], RULES)
        self.assertTrue(any("water_need" in e for e in errors), errors)

    def test_temperature_order(self):
        self.assertTrue(check([plant(temp_min_c=30, temp_max_c=15)], RULES))

    def test_indoor_cannot_be_hardy(self):
        self.assertTrue(check([plant(hardiness="hardy")], RULES))

    def test_duplicates_fail(self):
        errors = check([plant(), plant()], RULES)
        self.assertTrue(any("duplicate" in e for e in errors), errors)

    def test_duplicate_primary_dutch_name_fails(self):
        other = plant(scientific_name="Monstera adansonii", names_nl=("Gatenplant",))
        self.assertTrue(any("duplicate" in e for e in check([plant(), other], RULES)))

    def test_too_many_low_confidence_fails(self):
        plants = [plant(scientific_name=f"Monstera x{c}", names_nl=(f"N{c}",), confidence="low") for c in "abc"]
        self.assertTrue(any("low confidence" in e for e in check(plants, RULES)))


if __name__ == "__main__":
    unittest.main()

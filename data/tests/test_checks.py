import json
import re
import unittest
from collections import Counter
from dataclasses import replace
from pathlib import Path

from data.pipeline.checks import (KEEP_CAPITAL, LATER, MAX_QUESTIONS, RESULTS, SEASONS, SYMPTOMS, UNKNOWN, ChecksError,
                                  Knowledge, Routes, in_sentence, in_text, is_normal, place, symptoms_of)
from data.pipeline.curated import LANGUAGES, load

ROOT = Path(__file__).resolve().parents[2]
TOO_WET = {("soil", "wet"), ("soil", "moist"), ("roots", "mushy"), ("roots", "green"), ("touch", "mushy")}
SOAKED = {("soil", "wet"), ("roots", "mushy"), ("touch", "mushy")}
TOO_DRY = {("soil", "dry"), ("roots", "silver"), ("touch", "wrinkled")}


def text(texts: dict, key: str, p) -> str | None:
    """The lookup from shared/plant-db/README.md: the most specific wording for this plant."""
    for scope in (p.genus, p.plant_group, p.leaf_cycle, place(p)):
        if f"{key}@{scope}" in texts:
            return texts[f"{key}@{scope}"]
    return texts.get(key)


class ChecksTest(unittest.TestCase):
    """Every route of every plant that ships, walked to every end."""

    @classmethod
    def setUpClass(cls):
        cls.know = Knowledge.load(ROOT / "data/rules/checks.toml")
        cls.plants = load(ROOT / "data/curated/plants.tsv")
        cls.by_name = {p.scientific_name: p for p in cls.plants}
        routes = Routes(cls.know)
        cls.starts = {(p.scientific_name, season, symptom): routes.start(p, season, symptom)
                      for p in cls.plants for season in SEASONS for symptom in symptoms_of(p)}
        cls.nodes = [json.loads(n) for n in routes.nodes]
        cls.texts = {lang: json.loads((ROOT / f"shared/i18n/checks.{lang}.json").read_text(encoding="utf-8"))
                     for lang in LANGUAGES}

    def answers(self, question):
        return (*self.know.questions[question].answers, UNKNOWN)

    def paths(self, node, asked=()):
        body = self.nodes[node]
        if body[0] in RESULTS:
            yield asked, body
            return
        for answer, following in zip(self.answers(body[0]), body[1:], strict=True):
            if following is not None:
                yield from self.paths(following, (*asked, (body[0], answer)))

    def walk(self, name, season, symptom, **given):
        """The result for these answers; a question without an answer gets "I don't know"."""
        body = self.nodes[self.starts[name, season, symptom]]
        while body[0] not in RESULTS:
            body = self.nodes[body[1:][self.answers(body[0]).index(given.get(body[0], UNKNOWN))]]
        return body

    def test_every_path_is_safe_and_short(self):
        for start in set(self.starts.values()):
            if self.nodes[start][0] == "normal":
                start = self.nodes[start][1]
            for asked, (kind, *causes) in self.paths(start):
                seen = set(asked)
                where = f"{asked} -> {kind} {causes}"
                self.assertTrue(1 <= len(asked) <= MAX_QUESTIONS, where)
                self.assertEqual(len(asked), len({q for q, _ in asked}), where)
                if "too_dry" in causes:
                    self.assertTrue(seen & TOO_DRY and not seen & SOAKED, where)
                if "too_wet" in causes:
                    self.assertTrue(seen & TOO_WET and not (seen & TOO_DRY and not seen & SOAKED), where)
                if kind == "feel_soil_first":
                    self.assertFalse(seen & (TOO_WET | TOO_DRY), where)
                else:
                    self.assertIn(len(causes), {"one": (1, 2, 3), "two": (1, 2), "open": (1, 2, 3)}[kind], where)

    def test_every_question_and_result_has_words_that_fit_the_plant(self):
        seen = set()  # the wording depends only on these four, so each combination is walked once
        for (name, season, symptom), start in self.starts.items():
            p = self.by_name[name]
            key = (start, p.genus, p.plant_group, p.leaf_cycle, place(p))
            if key in seen:
                continue
            seen.add(key)
            needed, todo, done = {f"symptom.{symptom}", f"again.{symptom}", "again.yes", "again.no"}, [start], set()
            needed |= {f"result.{kind}.{part}" for kind in LATER for part in ("title", "text")}
            while todo:
                node = todo.pop()
                if node in done:
                    continue
                done.add(node)
                kind, *rest = self.nodes[node]
                if kind == "normal":
                    needed |= {"result.normal.title", "result.normal.text", "result.normal.more"}
                    todo += rest
                elif kind in RESULTS:
                    needed |= {f"result.{kind}.title"} | ({f"result.{kind}.text"} if kind != "one" else set())
                    needed |= {f"cause.{c}.{part}" for c in rest for part in ("name", "likely", "steps")}
                else:
                    offered = [(a, n) for a, n in zip(self.answers(kind), rest) if n is not None]
                    needed |= {f"question.{kind}", "answer.unknown"}
                    needed |= {f"answer.{kind}.{a}" for a, _ in offered if a != UNKNOWN}
                    todo += [n for _, n in offered]
            for lang, texts in self.texts.items():
                missing = [k for k in sorted(needed) if not text(texts, k, p)]
                self.assertEqual([], missing, f"{lang} {name}")

    def test_no_text_is_left_over(self):
        scopes = {s for p in self.plants for s in (p.genus, p.plant_group, p.leaf_cycle, place(p))}
        for key in self.texts["nl"]:
            base, _, scope = key.partition("@")
            self.assertTrue(not scope or scope in scopes, key)
            kind, name = base.split(".")[:2]
            known = {"symptom": SYMPTOMS, "question": self.know.questions, "answer": (*self.know.questions, UNKNOWN),
                     "result": (*RESULTS, *LATER), "again": (*SYMPTOMS, "yes", "no"), "cause": self.know.causes}[kind]
            self.assertIn(name, known, key)

    def test_known_cases(self):
        for name, season, symptom, given, kind, first in [
            ("Dracaena trifasciata", "growing", "drooping", {"soil": "wet", "touch": "mushy"}, "one", "too_wet"),
            ("Spathiphyllum wallisii", "growing", "drooping", {"soil": "dry", "change": "no"}, "one", "too_dry"),
            ("Ficus benjamina", "winter", "leaf_drop", {"change": "moved", "soil": "moist"}, "one", "moved"),
            ("Buxus sempervirens", "growing", "leaf_drop", {"caterpillars": "yes"}, "one", "box_moth"),
            ("Rosa", "growing", "spots", {"spot_look": "ring", "pest": "none"}, "one", "black_spot"),
            ("Hosta sieboldiana", "growing", "spots", {"spot_look": "holes"}, "one", "eaten"),
            ("Phalaenopsis", "growing", "yellow_leaves", {"roots": "mushy", "which": "all"}, "one", "too_wet"),
        ]:
            with self.subTest(name):
                self.assertEqual([kind, first], self.walk(name, season, symptom, **given)[:2])

    def test_unknown_soil_never_leads_to_water(self):
        self.assertEqual("feel_soil_first", self.walk("Goeppertia orbifolia", "growing", "drooping")[0])

    def test_orchids_are_asked_about_roots_and_air_plants_never_about_soil(self):
        for name in ("Phalaenopsis", "Tillandsia"):
            for season in SEASONS:
                for symptom in SYMPTOMS:
                    for asked, _ in self.paths(self.starts[name, season, symptom]):
                        self.assertNotIn("soil", dict(asked))

    def test_bare_in_winter_is_normal_only_for_plants_that_do_that(self):
        for name, season, symptom, expected in [
            ("Acer palmatum", "winter", "leaf_drop", True), ("Acer palmatum", "growing", "leaf_drop", False),
            ("Acer palmatum", "autumn", "drooping", False), ("Hosta sieboldiana", "autumn", "drooping", True),
            ("Prunus laurocerasus", "winter", "leaf_drop", False), ("Ficus benjamina", "winter", "leaf_drop", False),
            ("Tulipa gesneriana", "growing", "yellow_leaves", True), ("Cyclamen persicum", "winter", "leaf_drop", False),
            ("Acer palmatum", "autumn", "spots", False),
        ]:
            with self.subTest(f"{name} {season} {symptom}"):
                self.assertEqual(expected, is_normal(self.by_name[name], season, symptom))
                self.assertEqual(expected, self.nodes[self.starts[name, season, symptom]][0] == "normal")

    def test_names_in_a_sentence(self):
        for name, lang, expected in [("Vrouwentong", "nl", "vrouwentong"), ("Japanse esdoorn", "nl", "Japanse esdoorn"),
                                     ("IJsbloem", "nl", "ijsbloem"), ("Swiss cheese plant", "en", "Swiss cheese plant"),
                                     ("Snake plant", "en", "snake plant")]:
            self.assertEqual(expected, in_sentence(name, lang))
        first = {lang: {getattr(p, f"names_{lang}")[0].split(" ")[0] for p in self.plants} for lang in ("nl", "en")}
        for lang, words in KEEP_CAPITAL.items():
            self.assertEqual([], sorted(set(words) - first[lang]), lang)

    def test_every_rule_matches_a_plant(self):
        self.assertEqual([], self.know.unused_rules(self.plants))

    def test_every_group_is_used(self):
        groups = Counter(p.plant_group for p in self.plants)
        self.assertEqual(25, len(groups))

    def test_languages_have_the_same_keys(self):
        nl = self.texts["nl"]
        for lang, texts in self.texts.items():
            self.assertEqual(list(nl), list(texts), lang)
            for key, text in texts.items():
                with self.subTest(f"{lang} {key}"):
                    self.assertTrue(text.strip())
                    self.assertEqual(Counter(re.findall(r"\{\w+\}", nl[key])), Counter(re.findall(r"\{\w+\}", text)))
                    self.assertEqual(nl[key].count("\n"), text.count("\n"))

    def test_french_and_german_names_bring_their_own_possessive(self):
        for name, fr, de in [("Epipremnum aureum", "ton pothos", "deine Efeutute"),
                             ("Tradescantia zebrina", "ta misère", "dein Zebra-Ampelkraut"),
                             ("Agapanthus praecox", "ton agapanthe", "deine Schmucklilie")]:
            self.assertEqual((fr, de), (in_text(self.by_name[name], "fr"), in_text(self.by_name[name], "de")))
        for p in self.plants:
            self.assertRegex(in_text(p, "fr"), r"^(ton|ta [^aeiouhéèêœ])", p.scientific_name)
            self.assertRegex(in_text(p, "de"), r"^deine? [A-ZÄÖÜ]", p.scientific_name)
        start = r"(^|[.!?:]\s|\n)$"  # the name would need a capital there
        for lang, before in [("fr", rf"\b(ton|ta|la|le|une?|du|des)\s$|{start}"),
                             ("de", rf"\b(deine?\w?|eine?)\s$|{start}")]:
            for key, text in self.texts[lang].items():
                for found in re.finditer(r"\{plant\}", text):
                    self.assertNotRegex(text[:found.start()], before, f"{lang} {key}")


class KnowledgeTest(unittest.TestCase):
    def raw(self):
        return {
            "sources": {"test": "https://example.org"}, "causes": {"too_wet": 1, "too_dry": 1},
            "symptoms": {s: {"too_wet": 1, "too_dry": 1} for s in SYMPTOMS},
            "questions": {"soil": {"answers": ["wet", "dry"], "usual": [0.5, 0.5], "too_wet": [0.9, 0.1]}},
            "rule": [{"when": {"genus": "Rosa"}, "times": {"too_dry": 2}, "source": ["test"]}],
        }

    def test_accepts_the_minimum(self):
        Knowledge.parse(self.raw())

    def test_rejects_mistakes(self):
        def broken(change):
            raw = self.raw()
            change(raw)
            return raw
        for message, change in {
            "unknown cause": lambda r: r["rule"][0].update(times={"too_wett": 2}),
            "together 1": lambda r: r["questions"]["soil"].update(usual=[0.5, 0.6]),
            "needs a source": lambda r: r["rule"][0].update(source=["elsewhere"]),
            "conditions must be": lambda r: r["rule"][0].update(when={"colour": "red"}),
            "unknown question": lambda r: r["rule"][0].update(ask=["smell"]),
            "symptoms must be": lambda r: r["symptoms"].pop("spots"),
        }.items():
            with self.subTest(message), self.assertRaisesRegex(ChecksError, message):
                Knowledge.parse(broken(change))

    def test_equal_plants_share_their_routes(self):
        routes = Routes(Knowledge.load(ROOT / "data/rules/checks.toml"))
        monstera = load(ROOT / "data/curated/plants.tsv")[0]
        first = routes.start(monstera, "growing", "drooping")
        count = len(routes.nodes)
        self.assertEqual(first, routes.start(replace(monstera, scientific_name="Monstera obliqua"), "growing", "drooping"))
        self.assertEqual(count, len(routes.nodes))


if __name__ == "__main__":
    unittest.main()

import tempfile
import unittest
from dataclasses import replace
from pathlib import Path

from data.pipeline.curated import LANGUAGES, LoadError
from data.pipeline.descriptions import HEADER, Description, check, load
from data.tests.test_curated import plant


def describe(lang="nl", name="Monstera deliciosa", **changes):
    texts = dict(about="Een klimmer.", looks="Groot blad.", origin="Mexico.", wild="Bossen.", name="Heerlijk.")
    return Description(name, lang, tuple({**texts, **changes}.values()))


def everything(**changes):
    return [describe(lang, **(changes if lang == "nl" else {})) for lang in LANGUAGES]


class LoadTest(unittest.TestCase):
    def write(self, *rows):
        path = Path(tempfile.mkdtemp()) / "descriptions.tsv"
        path.write_text("".join("\t".join(r) + "\n" for r in rows), encoding="utf-8")
        return path

    def test_reads_a_row(self):
        rows = load(self.write(HEADER, ["Monstera deliciosa", "nl", "a.", "b.", "c.", "d.", "e."]))
        self.assertEqual([Description("Monstera deliciosa", "nl", ("a.", "b.", "c.", "d.", "e."), 2)], rows)

    def test_refuses_another_header_width_or_language(self):
        good = ["Monstera deliciosa", "nl", "a.", "b.", "c.", "d.", "e."]
        for rows in ([HEADER[::-1], good], [HEADER, good[:-1]], [HEADER, [good[0], "es", *good[2:]]]):
            with self.assertRaises(LoadError):
                load(self.write(*rows))


class CheckTest(unittest.TestCase):
    def assertProblem(self, part, descriptions):
        errors = check(descriptions, [plant()])
        self.assertTrue(any(part in e for e in errors), errors)

    def test_accepts_every_language_once(self):
        self.assertEqual([], check(everything(), [plant()]))

    def test_refuses_missing_double_and_unknown(self):
        self.assertProblem("no description (de)", everything()[:-1])
        self.assertProblem("described twice", everything() + [describe()])
        self.assertProblem("not a curated plant", everything() + [describe(name="Ficus nowhere")])
        self.assertProblem("keep the order", everything()[::-1])

    def test_refuses_unclean_text(self):
        for text, part in [("", "empty"), (" x.", "spaces around"), ("Een <b>.", "plain text"), ("Een  klimmer.", "plain text"),
                           ("Zonder punt", "full stop"), ("Is giftig.", "info card"), ("x" * 400 + ".", "longer"),
                           ("Betekent ‘heerlijk.", "quotation mark")]:
            with self.subTest(text=text):
                self.assertProblem(part, everything(about=text))

    def test_refuses_french_without_no_break_spaces(self):
        rows = everything()
        french = replace(rows[2], texts=("Le mot : « lierre ».", *rows[2].texts[1:]))
        self.assertProblem("no-break space", [*rows[:2], french, rows[3]])
        french = replace(french, texts=("Le mot\u00a0: «\u00a0lierre\u00a0».", *rows[2].texts[1:]))
        self.assertEqual([], check([*rows[:2], french, rows[3]], [plant()]))


if __name__ == "__main__":
    unittest.main()

import unittest

from data.pipeline.enrich import merge, parse_gbif, parse_wikidata


def binding(qid, name, nl=None, en=None):
    b = {"t": {"value": f"http://www.wikidata.org/entity/{qid}"}, "name": {"value": name}}
    if nl:
        b["nl"] = {"value": nl}
    if en:
        b["en"] = {"value": en}
    return b


class EnrichTest(unittest.TestCase):
    def test_parse_wikidata_single_match(self):
        result = parse_wikidata({"results": {"bindings": [binding("Q161077", "Monstera deliciosa", "gatenplant", "Monstera deliciosa")]}})
        self.assertEqual({"qid": "Q161077", "labels": {"nl": "gatenplant", "en": "Monstera deliciosa"}}, result["Monstera deliciosa"])

    def test_parse_wikidata_ambiguous_names_are_flagged(self):
        result = parse_wikidata({"results": {"bindings": [binding("Q1", "Hedera"), binding("Q2", "Hedera")]}})
        self.assertEqual(["Q1", "Q2"], result["Hedera"]["ambiguous"])
        self.assertNotIn("qid", result["Hedera"])

    def test_parse_gbif_accepts_only_plants(self):
        plant = {"usageKey": 11041822, "status": "ACCEPTED", "matchType": "EXACT", "kingdom": "Plantae",
                 "family": "Asparagaceae", "canonicalName": "Dracaena trifasciata"}
        self.assertEqual({"key": 11041822, "status": "ACCEPTED", "family": "Asparagaceae",
                          "canonical": "Dracaena trifasciata"}, parse_gbif(plant))
        self.assertIsNone(parse_gbif(dict(plant, kingdom="Animalia")))
        self.assertIsNone(parse_gbif({"matchType": "NONE"}))

    def test_gbif_rejects_a_match_on_a_higher_rank(self):
        kingdom = {"usageKey": 6, "status": "ACCEPTED", "matchType": "HIGHERRANK", "kingdom": "Plantae",
                   "canonicalName": "Plantae", "rank": "KINGDOM"}
        self.assertIsNone(parse_gbif(kingdom))

    def test_merge_keeps_retrieved_on_when_unchanged(self):
        old = {"A": {"qid": "Q1", "retrieved_on": "2026-01-01"}}
        self.assertEqual("2026-01-01", merge(old, {"A": {"qid": "Q1"}}, "2026-12-15")["A"]["retrieved_on"])
        self.assertEqual("2026-12-15", merge(old, {"A": {"qid": "Q9"}}, "2026-12-15")["A"]["retrieved_on"])
        self.assertEqual("2026-12-15", merge(old, {"B": {"qid": "Q2"}}, "2026-12-15")["B"]["retrieved_on"])



class GbifUrlTest(unittest.TestCase):
    def test_match_is_strict_and_limited_to_plants(self):
        from urllib.parse import parse_qs, urlparse
        from data.pipeline.enrich import gbif_match_url
        url = urlparse(gbif_match_url("Dahlia"))
        self.assertEqual("api.gbif.org", url.netloc)
        self.assertEqual({"name": ["Dahlia"], "strict": ["true"], "kingdom": ["Plantae"]}, parse_qs(url.query))


if __name__ == "__main__":
    unittest.main()

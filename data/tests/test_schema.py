import sqlite3
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


class SchemaTest(unittest.TestCase):
    def test_care_profile_has_v1_columns(self):
        db = sqlite3.connect(":memory:")
        db.executescript((ROOT / "shared/plant-db/schema.sql").read_text(encoding="utf-8"))
        columns = {row[1] for row in db.execute("PRAGMA table_info(care_profile)")}
        for name in ["category", "hardiness", "difficulty", "confidence", "fertilize_weeks"]:
            self.assertIn(name, columns)

    def test_enums_are_enforced(self):
        db = sqlite3.connect(":memory:")
        db.executescript((ROOT / "shared/plant-db/schema.sql").read_text(encoding="utf-8"))
        sid = "00000000-0000-5000-8000-000000000000"
        db.execute("INSERT INTO species (id, scientific_name) VALUES (?, 'X')", (sid,))
        base = dict(species_id=sid, water_need="low", soil_moisture="dry_between", light="shade",
                    humidity="low", repot_interval_months=24, toxicity_pets="none", toxicity_children="none",
                    category="indoor", hardiness="tender", difficulty="easy", confidence="high")
        bad = dict(base, category="space")
        cols = ",".join(bad)
        with self.assertRaises(sqlite3.IntegrityError):
            db.execute(f"INSERT INTO care_profile ({cols}) VALUES ({','.join('?' * len(bad))})", list(bad.values()))
        db.execute(f"INSERT INTO care_profile ({cols}) VALUES ({','.join('?' * len(base))})", list(base.values()))


if __name__ == "__main__":
    unittest.main()

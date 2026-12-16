# Plant DB schema

A read-only SQLite database, built by the data pipeline (`data/`) and shipped to both apps as one
versioned, signed file. Design: [ARCHITECTURE.md §7.1](../../docs/architecture/ARCHITECTURE.md).

- **IDs:** UUIDv5 from the project namespace and a stable source key ([`shared/ids/SPEC.md`](../ids/SPEC.md)).
- **`db_meta`** holds at least `schema_version`, `data_version` and `built_at`.
- **Search:** `fts_species` uses the FTS5 `trigram` tokenizer (substring and case-insensitive matching;
  queries need ≥ 3 characters). The tokenizer does **not** fold diacritics, because `remove_diacritics`
  needs SQLite 3.45+, which the iOS system SQLite may not have. The pipeline therefore also inserts
  accent-stripped variants of names.
- **Embeddings:** `species_embedding.vector` holds float32 or int8 vectors; `model` names the
  embedding model and version, so several can coexist during a migration.
- **Photos (schema v2):** `species_image` holds one row per reference photo: the detail image (`url_path`,
  `width` × `height`, long side ≤ 1024 px), a 320 px square thumbnail (`thumb_path`), the licence, the attribution
  to show, and the source page. `is_primary = 1` marks the photo shown in lists. Only open licences are allowed
  (CC0, CC BY, CC BY-SA; CC BY-NC-SA for the project's own photos). The image files are not in the database:
  they are served under `/data/plant-images/` and their SHA-384s are in `images.json`, which the signed manifest pins.
- **Provenance:** every imported fact has a `provenance` row (source, licence, retrieval date).

## Care profile fields (v1)

| Column | Values | Meaning |
|---|---|---|
| `water_need`, `soil_moisture`, `light`, `humidity` | enums in `schema.sql` | Consensus of public care guidance |
| `temp_min_c`, `temp_max_c` | °C | Comfortable range; below `temp_min_c` the plant suffers |
| `repot_interval_months` | > 0 | Typical interval for a healthy plant |
| `fertilize_weeks` | > 0 or NULL | Feeding interval in the growing season (spring–summer); NULL = rarely or never |
| `toxicity_pets`, `toxicity_children` | `none`, `mild`, `toxic`, `unknown` | `none` only when well established (charter §8.4) |
| `category` | `indoor`, `outdoor`, `both` | Where Dutch households usually keep it |
| `hardiness` | `hardy`, `half_hardy`, `tender` | Outdoors in a Dutch winter: survives / needs protection / must come in |
| `difficulty` | `easy`, `medium`, `hard` | For a beginner |
| `confidence` | `high`, `medium`, `low` | How strongly public sources agree on this profile |

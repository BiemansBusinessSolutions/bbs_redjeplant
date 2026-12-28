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
  The other rows (`is_primary = 0`) are the gallery of the plant, best first: iNaturalist's own files under `/data/gallery/`,
  with a long side of at most 1024 px (`url_path`) and 500 px (`thumb_path`).
- **Descriptions:** `species_text` holds a few sentences about each plant in every language of the apps, in five sections:
  `about` (in general), `looks`, `origin` (where it comes from), `wild` (where it grows in nature) and `name` (what its name
  means). Plain text. The table came during schema v5, so an app must do without it: older v5 releases do not have it.
- **Provenance:** every imported fact has a `provenance` row (source, licence, retrieval date).

## Schema version

Installed Android apps fetch new releases by themselves, and take only the schema version they were made for
([ADR 0021](../../docs/adr/0021-plant-data-updates-on-android.md)). So raise `SCHEMA_VERSION` in `data/pipeline/build.py`
for every change that an installed app could not read: a table or column, but also a new value for a care field, a symptom or a
kind of result. Raise `PlantDbUpdates.SCHEMA` in the Android app with it. New plants, facts, questions, causes and texts need no
new version, and neither does a new table that installed apps never look at (`species_text`). A plant keeps its id, and after a new scientific name the former one stays as a synonym;
`data/pipeline/compatible.py` checks this at each release.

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

## The plant check (schema v3)

"Red mij" asks what is wrong with a plant and gives careful advice. The pipeline works every route out beforehand from
[`data/rules/checks.toml`](../../data/rules/checks.toml), so the apps only walk it and always agree with each other.
Decision: [ADR 0019](../../docs/adr/0019-plant-check-routes.md).

**Start.** `species_check` gives the plant's `routes` number. The season follows from the month: April to September
`growing`, October and November `autumn`, December to March `winter`. With the symptom the user picked,
`check_route` gives the first node. Offer only symptoms that have a row: a cactus has no leaves to lose.

**Walk.** `check_node.body` is a JSON array. When its first item is the name of a row in `check_question`, it is a
question: the items after it are the next node for each answer, in the order of `check_question.answers`. `null` means
that the answer does not fit this plant: do not show it. The last answer is always `unknown` ("I don't know"). When
the app already knows an answer (where the plant stands, when it was fed), it may follow that answer without asking.
A route never has more than four questions.

**End.** Any other first item is a result, followed by the causes with the likeliest first:

| Result | Meaning |
|---|---|
| `one` | One cause fits best: the first. The next ones, if any, are for when the first was tried before and did not help ([user-db](../user-db/README.md#plant-checks)) |
| `two` | Two causes fit about equally well |
| `open` | The answers do not point one way: up to three causes to go through |
| `feel_soil_first` | It could be too much or too little water, and nobody looked. Other likely causes may follow |
| `normal` | The plant does this every year in this season. The next item is not a cause but the node to go on with when the user says there is something else |

**Words.** The texts are in [`shared/i18n/checks.<lang>.json`](../i18n/), and since schema v4 also in `check_text`, for apps that
fetch new data by themselves. A changed text reaches those apps with the next data release. In a text, `{plant}` is `species_check.name_<lang>`.
In French and German (schema v5) that name comes with its possessive, because it depends on the gender ("ta misère", "dein Efeu"). So those
texts never put "your" before `{plant}` or start with it, and in German it is always the subject of the sentence. The keys are
`symptom.<symptom>`, `question.<question>` (some have a `.hint`), `answer.<question>.<answer>`, `answer.unknown`,
`result.<result>.title` and `.text`, `result.normal.more` (the button to go on), and `cause.<cause>.name`, `.likely` (a sentence) and `.steps` (one step per
line). A key can have a version for certain plants after an `@`. Take the first that exists:
`<key>@<genus>`, `<key>@<plant_group>`, `<key>@<leaf_cycle>`, `<key>@<place>`, `<key>`.

**The safety rule.** A plant hangs and yellows from too much water as well as from too little. So `too_dry` only
appears when the user saw dry soil, silver-grey roots or a wrinkled leaf, and `too_wet` only after a look at the soil,
the roots or the plant. `data/tests/test_checks.py` walks every route of every plant to prove it.

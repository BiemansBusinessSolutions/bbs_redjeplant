# Plant data pipeline

Builds the read-only plant database (`plant.db`) that both apps ship and download. Python 3.12+, standard library only.

| Path | What it is |
|---|---|
| `curated/plants.tsv` | One row per plant: names and care profile (CC BY-NC-SA 4.0). |
| `curated/ids.toml` | Pins a plant's id to a Wikidata or GBIF key (ambiguous or hybrid names). |
| `rules/toxicity.toml`, `rules/care.toml` | Sourced facts that every row must respect (charter §8.4). |
| `sources/*.json` | Cached answers from Wikidata (CC0) and GBIF (CC BY 4.0), committed. |
| `pipeline/` | `enrich`, `validate`, `build`, `sign.sh`, `verify.sh`. |

## Names
People must find a plant under the name they know, so a row carries every name in use:
- `name_nl`, `name_en`: `|`-separated. The first is shown, the rest are searched (trade names, genus names such as "Sansevieria").
- `scientific_name`: the accepted name (Dracaena trifasciata).
- `synonyms_la`: former or alternative scientific names (Sansevieria trifasciata), searched as well.

Wikidata's Dutch and English labels are added as extra names when they are new.

## Commands
```sh
python -m data.pipeline.enrich              # resolve new names (add --refresh to re-ask all)
python -m data.pipeline.validate            # the rule check CI runs
python -m data.pipeline.build out --data-version YYYY.MM.DD
python -m unittest discover -s data/tests -t .
```
Releases are made by the `data-release` workflow (signed with ML-DSA-65, owner approval).

# Plant data pipeline

Builds the read-only plant database (`plant.db`) that both apps ship and download. Python 3.12+, standard library only.

| Path | What it is |
|---|---|
| `curated/plants.tsv` | One row per plant: names and care profile (CC BY-NC-SA 4.0). |
| `curated/ids.toml` | Pins a plant's id to a Wikidata or GBIF key (ambiguous or hybrid names). |
| `curated/descriptions.tsv` | The descriptions: one row per plant and language, one column per section (CC BY-NC-SA 4.0). |
| `rules/toxicity.toml`, `rules/care.toml` | Sourced facts that every row must respect (charter §8.4). A toxicity rule is per genus, or per species where one differs. |
| `rules/checks.toml` | What is usual for which plant when something is wrong: causes, symptoms, questions, and rules with their source. `pipeline/checks.py` turns it into the question routes of the plant check. |
| `curated/images.tsv` | The reference photo per plant (iNaturalist photo id, detail size, `auto` or `reviewed`). |
| `curated/gallery.tsv` | The other photos of each plant, best first (iNaturalist photo id, extension, size). |
| `sources/*.json` | Cached answers from Wikidata (CC0), GBIF (CC BY 4.0) and iNaturalist (photo candidates with licence and attribution), committed. |
| `pipeline/` | `enrich`, `images`, `validate`, `build`, `sign.sh`, `verify.sh`. |

## Photos
One reference photo per plant, chosen for a "garden centre" look: a potted plant or a typical leaf, sharp, evenly lit,
on a plain background ([ADR 0014](../docs/adr/0014-reference-photos.md)). Only CC0, CC BY and CC BY-SA photos;
never copied from shops or other commercial sites (charter §8.3).
- `images candidates` asks iNaturalist; cultivated observations come first.
- `images verify` checks each candidate's species ID: someone besides the observer agrees, nobody disagrees.
  Cultivated observations are never "research grade", so this is the ID check; CI refuses unverified picks.
- `images pick` ranks them (verified ID, plain border, sharp centre) and writes `images.tsv`.
- `images choose "<name>" <photo id>` sets a photo by hand (`reviewed`); `choose "<name>" none` records that no
  candidate is good enough (the app shows a placeholder). `pick` never changes `reviewed` or `none` rows.
- `images render <dir>` writes the WebP files and `images.json`; `build --images <dir>` pins it in the manifest.
- `images gallery "<name>" <photo id>...` sets the other photos of a plant, at most 11, best first
  ([ADR 0024](../docs/adr/0024-plant-gallery.md)). They come from the same verified candidates and are not rendered.
`pick`, `choose`, `gallery` and `render` need Pillow: `pip install --require-hashes -r data/requirements-images.txt`.

## Names
People must find a plant under the name they know, so a row carries every name in use:
- `name_nl`, `name_en`, `name_fr`, `name_de`: `|`-separated. The first is shown, the rest are searched (trade names, genus names such as "Sansevieria").
- `gender_fr`, `gender_de`: the gender of the first name (`m`, `f`; in German also `n`), for "ton pothos" and "deine Monstera" in the plant check.
- `scientific_name`: the accepted name (Dracaena trifasciata).
- `synonyms_la`: former or alternative scientific names (Sansevieria trifasciata), searched as well.
- `plant_group`: plants that get into trouble the same way (`cactus`, `prayer_plant`, `acid_lover`...). The rules and
  the wording of the plant check build on it. `leaf_cycle`: what the leaves do in a normal year here, so the check
  does not call a bare maple in January ill.

Wikidata's Dutch and English labels are added as extra names when they are new.

## Descriptions
`descriptions.tsv` has the texts of the plant page: `about`, `looks`, `origin`, `wild` and `name`, in every language of the apps.
- Write them yourself in plain, short sentences; never copy from a book or a site. Check facts against a source such as Kew's
  Plants of the World Online, and leave out what you cannot confirm or what is only told ("a legend says" is fine when it is one).
- A change goes into all four languages. French uses "tu" and « », German "du" and „“.
- Nothing about toxicity: that is on the info card. Also nothing that sounds like an invitation to eat a plant that the card warns about.
- Keep the order of `plants.tsv`. `validate` checks this, and that no plant or language is missing.

## Commands
```sh
python -m data.pipeline.enrich              # resolve new names (add --refresh to re-ask all)
python -m data.pipeline.validate            # the rule check CI runs
python -m data.pipeline.images candidates   # photo candidates (add --refresh to re-ask all)
python -m data.pipeline.images verify       # species-ID check of every candidate
python -m data.pipeline.images pick         # choose one photo per plant (Pillow)
python -m data.pipeline.images choose "Monstera deliciosa" 135050254   # or: none
python -m data.pipeline.images gallery "Monstera deliciosa" 135050255 135050256   # without ids: no gallery
python -m data.pipeline.images render img   # WebP files + images.json (Pillow)
python -m data.pipeline.build out --data-version YYYY.MM.DD [--images img]
python -m unittest discover -s data/tests -t .
```
Releases are made by the `data-release` workflow (signed with ML-DSA-65, owner approval). Installed Android apps fetch them by
themselves once the site has them, which is after the next push to `main`; `data.pipeline.compatible` checks that they can.

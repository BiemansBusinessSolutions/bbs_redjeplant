# Fact icons

`facts.json` holds the icons for toxicity, light and water, for every app. Each icon is a list of filled paths on a
32 × 32 grid, drawn in order; `fill` is a name in `colors`. The colours are the same in light and dark mode, because
every icon brings its own ground.

| Fact | Data field | Icons |
|---|---|---|
| Toxic for pets | `toxicity_pets` | `pets.none` green, `pets.mild` orange, `pets.toxic` red, `pets.unknown` grey with a question mark |
| Toxic for people | `toxicity_children` | `people.none`, `people.mild`, `people.toxic`, `people.unknown`: the same colours |
| Light | `light` | `light.full_sun`, `light.bright_indirect`, `light.partial_shade`, `light.shade` |
| Water | `water_need` | `water.high` full drop, `water.medium` half full, `water.low` nearly empty |

## Rules

- Toxicity is one row: both icons and one word, `[paw] [person] Giftig`, when pets and people have the same rating. When
  the ratings differ, each icon gets its own word, in the same size: `[paw] Giftig` `[person] Licht giftig`. Neither is a
  subtitle of the other.
- Unknown is never green and never left out. Both unknown: "Giftigheid onbekend". One of them: "Onbekend".
- Colour is never the only signal: a word stands next to every icon.
- Screen readers get the full sentences ("Giftig voor huisdieren", "Licht giftig voor mensen"); the icons are hidden
  from them.

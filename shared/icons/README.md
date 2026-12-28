# Icons

Two sets, for every app: `facts.json` says something about a plant, `actions.json` is something to press.

## Fact icons

`facts.json` holds the icons for toxicity, light and water, for every app. Each icon is a list of filled paths on a
32 × 32 grid, drawn in order; `fill` is a name in `colors`. The colours are the same in light and dark mode, because
every icon brings its own ground.

| Fact | Data field | Icons |
|---|---|---|
| Toxic for pets | `toxicity_pets` | `pets.none` green, `pets.mild` orange, `pets.toxic` red, `pets.unknown` grey with a question mark |
| Toxic for people | `toxicity_children` | `people.none`, `people.mild`, `people.toxic`, `people.unknown`: the same colours |
| Light | `light` | `light.full_sun`, `light.bright_indirect`, `light.partial_shade`, `light.shade` |
| Water | `water_need` | `water.high` full drop, `water.medium` half full, `water.low` nearly empty |

### Rules

- Toxicity is one row: both icons and one word, `[paw] [person] Giftig`, when pets and people have the same rating. When
  the ratings differ, each icon gets its own word, in the same size: `[paw] Giftig` `[person] Licht giftig`. Neither is a
  subtitle of the other.
- Unknown is never green and never left out. Both unknown: "Giftigheid onbekend". One of them: "Onbekend".
- Colour is never the only signal: a word stands next to every icon.
- Screen readers get the full sentences ("Giftig voor huisdieren", "Licht giftig voor mensen"); the icons are hidden
  from them.

## Action icons

`actions.json` holds line icons on a 24 × 24 grid: each is a list of paths, drawn with round ends in the colour of the
text. Most come from [Lucide](https://lucide.dev) (ISC licence); `water`, `dry` and `pot` are our own.

### Rules for buttons

- A button is an icon. Its name is not on the screen, but always there for screen readers, and it shows when a mouse
  rests on it (site) or a finger is held on it (Android; on the iPhone with large letters).
- An icon that is not clear by itself may have no words when pressing it does no harm: people try it once and know it.
  Where there is room, the lifebuoy and "easy" get their word.
- Words stay on what is hard to undo or costs money (paying, cancelling, deleting, replacing a code, restoring a backup),
  and where the words are the choice ("Every 9 days", an answer in the plant check).
- What looks like a link goes to a page to read, such as the terms or a source. Everything else looks like a button.
- The main menu of the site has words below its icons: people have to find those three places at first sight.
- What was done shows after pressing: a message with undo, or the names of the filters that are on.

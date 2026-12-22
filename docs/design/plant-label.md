# The nursery bench: visual direction

**Date:** 2026-12-22 · Applies to the web app; the native apps follow it with their own platform's controls.

A nursery puts its plants where they want to stand: sun-lovers out in front, shade plants under the netting, each with
a label on a stake. Red je plant is ordered the same way. The colour of the ground tells you how much light a plant
wants, before you read a word.

## Building blocks

| Part | Rule |
|---|---|
| **Ground** | One colour per kind of light, edge to edge. Used for the benches in the guide, the top of a plant's page and each plant in *My plants*. Never used for anything but light. |
| **Label** | Photo on top, name below it, facts at the bottom. White (dark green in dark mode), 6 px corners, no border and no shadow. |
| **Stake and soil** | Every label stands in a strip of soil. In the guide the labels are pushed in at uneven depths; the depth follows from the plant's id, so it never changes between visits. |
| **Finder** | The first screen is the question "Welke plant heb je?" with the answer typed at headline size. The benches below thin out while you type. One line says what you get. There is no separate landing page. |
| **Sign** | The top of a plant's page: the ground colour, the name as large as fits, what the plant wants, one button. Soil closes it off. |
| **Pictograms** | Solid shapes: water (one to three drops), light, pets, children. A struck-through paw means toxic; a question mark means unknown. Always paired with text, visible or for screen readers. Labels show no light pictogram, because the bench has a heading that says it. |
| **Names and headings** | Sofia Sans Extra Condensed 800. |
| **Text** | Sofia Sans. Scientific names in italics. Both fonts are OFL and self-hosted. |
| **Controls** | Rectangular with 6 px corners, at least 44 px high. Filters are underlined words, not pills. |

## Colour

Tokens are in `shared/design-tokens/tokens.json`; the ground colours are in `apps/web/src/lib/ui/app.css`
(`--sun`, `--bright`, `--half`, `--dark`, each with a text colour and a dark-mode value).

- `field` (deep green): the header and the finder.
- `brand` (pink): the one thing to notice on a screen. Do not use it for decoration or for warnings.
- `primary` (green): buttons, links and pictograms.
- `warning` (rust orange): toxic or needs attention, nothing else.
- `soil`: only the strip that labels stand in.

## Behaviour

- Logging water takes one tap from *My plants*, always with an undo.
- Without a search, the guide shows every plant, so nobody has to know a name first. Each bench opens with plants many
  people own and that have a good photo (`frontRow.ts`); the rest follows by name.
- A bench is one row that scrolls sideways; "Toon alle" unfolds it into rows. Back from a plant returns to the same spot.
- While the plants load, the empty benches are already there, so nothing jumps.
- "Not toxic to pets" lists only plants known to be safe. Unknown is never shown as safe.
- The only animation is labels moving into place. It is off with reduced motion.

## Texts

- Write what someone would say across the counter: "Deze heb ik", not "Toevoegen aan Mijn planten".
- Do not explain or praise the app, and do not reassure people about things they did not ask.
- Give no introduction above something that speaks for itself.

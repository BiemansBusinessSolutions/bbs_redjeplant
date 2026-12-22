# The plant label: visual direction

**Date:** 2026-12-22 · Applies to the web app; the native apps follow it with their own platform's controls.

Every plant in a Dutch garden centre comes with a label on a stake: a photo, a large name and a few pictograms for
water and light. Red je plant uses that label as its one visual idea, because it already answers the question
people come with.

## Building blocks

| Part | Rule |
|---|---|
| **Label** | Photo on top, name below it, facts at the bottom. White (dark green in dark mode), 6 px corners, no border and no shadow. |
| **Stake and soil** | Only where labels are *planted*: the start screen, *My plants* and the logo. Search results have none. |
| **Pictograms** | Solid shapes, always in the same order: water (one to three drops), light, pets, children. A struck-through paw means toxic; a question mark means unknown. Always paired with text, visible or for screen readers. |
| **Names and headings** | Sofia Sans Extra Condensed 800. Long Dutch plant names stay large on a phone. |
| **Text** | Sofia Sans. Scientific names in italics. Both fonts are OFL and self-hosted. |
| **Lists of facts** | Rows with a thin line under each and one heavy line on top, not a card per fact. |
| **Controls** | Rectangular with 6 px corners, at least 44 px high. |

## Colour

Tokens are in `shared/design-tokens/tokens.json`.

- `field` (deep green): the header and the start screen.
- `brand` (pink): the one thing to notice on a screen. Do not use it for decoration or for warnings.
- `primary` (green): buttons, links and pictograms.
- `warning` (rust orange): toxic or needs attention, nothing else.
- `soil`: only the strip that labels stand in.

## Behaviour

- Logging water takes one tap from *My plants*, always with an undo.
- Without a search, the guide shows every plant with filters, so nobody has to know a name first.
- "Not toxic to pets" lists only plants known to be safe. Unknown is never shown as safe.
- The only animation is the labels being planted on the start screen. It is off with reduced motion.

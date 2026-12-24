# Plant drawings

How every plant is drawn, shared by the web app and the native apps. What the drawings should look like is in
[docs/design/drawn-plants.md](../../docs/design/drawn-plants.md).

`recipes.json` is **generated**. Recipes are written in `apps/web/src/lib/draw/species.ts`, and
the two lists of the start screen in `apps/web/src/lib/search/frontRow.ts`; after a change there, or in
`plant.ts`, `shapes.ts`, `life.ts` or `swing.ts`, run

```sh
pnpm --filter @rjp/web exec vitest run draw-shared -u
```

The web tests fail while the generated files are out of date.

| Key | Meaning |
|---|---|
| `recipes` | Per scientific name, the layers of growth from back to front. The fields of a layer are those of `Layer` in `plant.ts`. |
| `genera` | Per genus, the species whose drawing a relative without its own recipe borrows. |
| `plain` | The layers for a plant with no recipe and no relative. |
| `pots` | The pot colours the app picks from; `potFor` in `species.ts` picks one. |
| `potColours` | Every pot colour people can choose, by its name in the user DB. |
| `potShapes`, `potDecorations` | The names in the user DB; the place of a shape in the list is its number in the drawing. A pot with a decoration that is not in the list has none: `face` used to be one, and now every pot has it. |
| `frontRow` | The species the guide opens with; the rest follows by name. |
| `trios` | Three plants for the start screen, a new trio every day: `trios[day of the month % length]`. |

A leaf is `[shape, colours, pattern?, pattern colour?]`, a flower `[shape, main colour, second colour, heart]`.

## Implementations

- TypeScript, the reference: `apps/web/src/lib/draw/`.
- Kotlin: `apps/android/core/src/main/kotlin/nl/redjeplant/core/draw/`.
- Swift: `apps/ios/Packages/RJPCore/Sources/RJPCore/Draw/`.

All three write the same SVG text. [`conformance/drawings/drawings.json`](../conformance/drawings/) has, for every recipe,
the first 16 hex digits of the SHA-256 of that text at three amounts of droop, and the rounded places the care facts
point at. The pot is `#FF5A36`, with the shape `index % 3`; the id prefix (`p0`, `p1`, …) is written as `p`. A changed
renderer therefore needs the same change in the other two.

`looks` in the same file has the checksums for what people can choose for their own plant (pot, size), drawn for each
plant in `looksOn` at a droop of 0 and 0.4, with the plant's name as the seed.

`symptoms` has one checksum per recipe for the plant check: the plant with yellow leaves, drooping, brown, dull, small and
hardly any leaves (`symptoms.ts`, `core/draw/Symptoms.kt`), the six drawings one after the other in that order.

`acts` has the checksums of the animations (`life.ts`, `core/draw/Life.kt`), at several moments of each, and `swing` the
angles of the legs while somebody scrolls (`swing.ts`, `core/draw/Swing.kt`).

The Kotlin port uses `StrictMath`, which gives the same digits as JavaScript. A platform whose `sin`, `cos` or `pow`
differs in the last digit can round a number to the other side; compare the numbers with a tolerance of 0.1 there.

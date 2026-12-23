# My plants, made your own

**Date:** 2026-12-22 · **Status:** approved by the owner · web app and Android app, one pull request per step

A tester asked for plants that look like the ones at home, and for watering advice that fits where they stand. Every
field is optional: someone who fills in nothing keeps the shelf they have.

## Steps

1. **Pot, size and drawing.** A screen from the plant's page, with the plant in view while you choose: ten pot colours,
   four shapes, something on the pot, the height of the plant, the width of the pot, and another plant's drawing.
2. **Place, rhythm and amount.**
   - Place in the same four words for light as the guide (`light_at_location`). A plant that needs a lot of light and
     stands in the shade gets a line about it.
   - The suggested rhythm starts from the species: ×0.75 in the sun, ×1.25 in half shade, ×1.5 in the shade; ×0.8 for a
     plant more than 3 times as high as its pot is wide, ×1.2 for one less than 1.5 times. It never changes a reminder
     someone set.
   - *De grond is nog nat* asks again two days later. After two times in a row the app offers a longer rhythm, and after
     watering early twice in a row a shorter one. The user decides.
   - The exact rules are in [`shared/user-db/README.md`](../../../shared/user-db/README.md#watering), with test vectors.
   - The amount is a guess from the pot: about 0.47 × width³ ml of soil (width in cm), of which 20% for plants that like
     to dry out and 15% for others. None for pots over 21 cm, orchids in bark, air plants and garden plants.
3. **Own photo in a frame.** Made smaller and kept on the device; shown in the overview if the user wants. The backup
   includes photos before this ships.
   - The picture is a row in the user DB, not a file: it is saved, deleted and restored together with its plant.
   - The rules are in [`shared/user-db/README.md`](../../../shared/user-db/README.md#photos).
4. **Cut-out.** The background removed on the device, after plant recognition is in the app, with the same engine. The
   framed photo stays available, because a cut-out does not always work.
   - The model, the steps and the test results: [ADR 0020](../../adr/0020-plant-cutouts.md).

## Approaches considered

- **"Still wet" as a care event** rather than a column: it shows in the log, can be undone like the rest, and the offer of
  another rhythm follows from the log alone.
- **Pots as our own drawings** rather than system emoji, which look different on every phone and do not fit the style.
- **Sizes in smaller steps than in real life** rather than to scale: a 20 cm plant next to one of 150 cm would be a dot.
- **Cut-outs with an open model in the app** rather than ML Kit, which sends device and usage data to Google.

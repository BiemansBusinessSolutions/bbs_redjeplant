# Drawn plants: visual direction

**Date:** 2026-12-22 · Applies to the web app; the native apps follow it with their own platform's controls.

Every plant is a drawing in flat shapes, and the drawing tells you something. It hangs when the plant wants water, and
on a plant's page the care facts stand beside it, and on a wide screen they point at the part they are about. Around the drawings the screens stay plain: one
ground colour, one typeface, few lines.

## The drawings

They are made in the browser from a short recipe per species; there are no image files.

| File (`apps/web/src/lib/draw/`) | What it does |
|---|---|
| `species.ts` | One recipe per scientific name: how it grows (`stalks`, `blades`, `crown`, `trail`, …), its leaf, its flower or fruit, and its colours. Also picks the pot. |
| `shapes.ts` | The leaf, flower and fruit shapes. |
| `plant.ts` | Turns a recipe into SVG, scaled to fit 300 × 400. `droop` runs from 0 (upright) to 1 (hangs over the pot). |
| `life.ts` | The face, the legs, and what happens in an animation, all as a function of the time in it. |
| `swing.ts`, `scroll.ts` | The springs in the legs, and how scrolling moves them. |
| `playing.svelte.ts` | Plays an animation once. |
| `Plant.svelte` | Puts a drawing on the page. It is hidden from screen readers, so the plant's name always stands next to it. |

The native apps draw the same plants. The recipes go to them through [`shared/drawings/`](../../shared/drawings/README.md),
and the Android app has a Kotlin port of `plant.ts`, `shapes.ts`, `life.ts` and `swing.ts`, the iPhone app a Swift port. Both
must give the same result. After a change to a drawing, regenerate the shared files; after a change to one of those four,
change both ports too.

- A species without a recipe borrows the one of its genus, or else a plain leafy plant. New species can go live before
  they have a drawing.
- Make a plant recognisable by one or two things people know it by (the holes in a monstera, the yellow edge of a snake
  plant), not by detail.
- The same species always looks the same. The pot depends on the species, or on the plant itself in *My plants*.
- **People can change how their own plant looks** (the pencil on its page): ten pot colours, four shapes,
  something on the pot, the height of the plant, the width of the pot, and the drawing of another species. Whatever they
  leave open stays as the app picks it, so nobody has to fill in anything. The names are in `species.ts`
  (`POT_COLOURS`, `POT_SHAPES`, `POT_DECORATIONS`) and in the user DB; never rename one. The app itself only picks from the
  first five colours and three shapes, so that the pots people already have stay the same.
- **Or its own photo**, in an arched yellow frame of 3 by 4 that stands where the pot would. A photo does not hang when the
  plant is thirsty: the text and the yellow button say it. While someone changes the pot, the size or the drawing, they see
  the drawing.
- **Or the plant cut out of that photo**, on the shelf like a drawing, with a soft edge and nothing added to the photo. To correct it,
  people tap the whole photo, in which everything that is not cut out is faded.
- What stands on a pot is a drawing of our own, never a system emoji: those look different on every phone. It is dark on
  a light pot and light on a dark one.
- **Every pot has a face, always.** What people put on the pot stands around it and never on it. It smiles, and looks sad
  when the plant hangs or, in the plant check, when something is wrong with it. Only on the page about the costs does a
  pot with a sign on it have no face: there the sign is what it is about.
- What stands on the pot has a colour that people can choose (`decorationColour` in `plant.ts` picks one when they do not).
  The colour of the pot itself is not offered, because it would not show.
- **The plant sits in its pot**, with two short legs over the edge at the bottom. They need about 10 units of room below the
  300 by 400 of the drawing, and nothing may cut them off there. They hang in front of the shelf. They swing when the page scrolls, each plant a little
  differently.
- The plant grows with its height and the pot with its width, in smaller steps than in real life (`sizes` in
  `species.ts`): a plant of 20 cm must still be clear next to one of 150 cm.
- In the plant check the same drawing shows the symptom: leaves turn yellow, brown or dull, get smaller, hang or are gone
  (`lib/draw/symptoms.ts`, `core/draw/Symptoms.kt`). It works on the recipe, so a new plant needs nothing extra.
- **Care is shown** (`life.ts`): the plant gets water from a can or food from a bottle, is lifted into a larger pot, shakes off
  its insects, or has its hair cut, and is happy with it at the end, with stars. It starts at the press, plays once, and
  undo stops it. After repotting the larger pot stays for as long as the page is open; the width that people filled in is
  not changed. In front of a photo the can, the insects and the scissors come where a plant usually has its pot and its leaves.
  Moving and "still wet" have nothing to show.
- Someone who turned animations off on their device sees no animations: the plant is well at once, and its legs hang still.
- A drawing does not replace a photo for telling plants apart: the photo stays on the plant's page.

## Screens

- **Around every page of the site:** the menu stands at the bottom, within reach of a thumb, with an icon and a word for each
  of its three places. On a wide screen it is a floating bar in the middle. The header has only the name and the language
  (a flag that opens the list of languages by their own names). It stays in view, except on `/costs` and on the page for
  the look of a plant, which need the height. There is no footer; only the settings end with one line about the maker.
- **The mascot** (`lib/ui/mascot.svelte.ts`) stands big beside the question on the start page and the guide. While people
  scroll it shrinks into the header, where its lifebuoy hangs over the edge. With reduced motion it is in one of the two places.
- **Start and guide:** the question "Hoe heet je plant?", three plants to press at once, and below them every plant on
  shelves. While you type, the best match is drawn. The three plants change every day (`frontRow.ts`).
- **A plant's page:** the drawing on peach, with water, light, soil and toxicity beside it. The photo is below.
  From 1024 px wide the facts stand around the plant and a line runs from each to its part of the drawing. Below that
  there is no room for lines: the plant stands on the left and the facts are one column on the right. Phone apps use the
  same layout.
  Each fact starts with a coloured icon: sun and cloud for light, a drop that is more or less full for water, a paw and
  a person for toxicity. The set and its rules are in [shared/icons](../../shared/icons/README.md), for all apps.
- **Your own plant's page:** one row of icon buttons stands right below the plant, within reach of a thumb: water, "still wet"
  when it wants water, the plant check, the pencil and a plus. The plus opens the other care (food, repotting, pruning,
  pests, moving). Its name and place are changed with the pencil too.
  Care that was not logged at the time is added with the plus next to the care log, with its date and time: it is not for
  every day, so it does not stand between the buttons.
- **My plants:** your plants on a dark shelf, thirstiest first. A plant that is due hangs, and its button is yellow.
  Watering takes one tap, always with an undo. The rhythm comes from the reminder, or else from the species
  (`thirst.ts`).

- **Where the money goes** (`/costs`, `lib/costs/`): the page stands still while scrolling tells the story. A coin falls into
  a watering can, the can pours into a pipe, and every branch waters a plant that stands for a cost. It names kinds of
  costs only: no amounts, no shares, no companies, and every cost gets the same pipe and the same size, so that nothing
  suggests how much goes where. What the page says must stay true: change it when a cost comes or goes. With reduced motion or on a
  very low screen it is an ordinary page with the same texts and still drawings.

## Colour and type

Tokens are in `shared/design-tokens/tokens.json`; `apps/web/src/lib/ui/app.css` gives them roles.

- `background` (lilac) for most screens, `stage` (peach) for a plant's page, `shelf` (aubergine) for *My plants*. Lilac
  and peach have a darker `floor` that the pots stand on.
- `accent` (sun yellow): what is due today. `brand` (red-orange): the page you are on. `warning`: toxic or needs
  attention. Never colour alone: the words say it too.
- Rethink Sans (OFL, self-hosted) for everything, headings at 800. Scientific names in italics.
- Controls are at least 44 px high.
- Buttons are icons; when they have words is in [shared/icons](../../shared/icons/README.md).

## Behaviour

- Back from a plant returns to the same spot in the guide.
- "Not toxic to pets" lists only plants known to be safe. Unknown is never shown as safe.
- Plants grow in once on the start page. With reduced motion they are simply there.

## Texts

- Write what someone would say: "Deze heb ik", not "Toevoegen aan Mijn planten".
- Do not explain or praise the app, and do not reassure people about things they did not ask.
- Give no introduction above something that speaks for itself.
- Toxicity is said once per plant, next to the drawing: for pets ("huisdieren", not cats and dogs) and for people. Do not
  add what to do when someone eats it.

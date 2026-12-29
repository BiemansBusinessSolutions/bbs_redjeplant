# User DB schema

The local SQLite database of each device (iOS via GRDB, web via SQLite WASM). Both apps run **the
same migration files**. Rationale: [ARCHITECTURE.md §7.2](../../docs/architecture/ARCHITECTURE.md).

## Rules
- Migrations are **append-only**. Files run in lexical order, each exactly once.
- Every platform's runner enables `PRAGMA foreign_keys = ON` on every connection.
- **Never edit a migration once it is merged.** Add a new file (`0002_….sql`) and add its SHA-256 to
  [`migrations.lock.json`](migrations.lock.json). CI enforces this twice:
  - the lock must match the files (`tools/shared-check/test/user-db.test.ts`);
  - on pull requests, the lock is **append-only** compared with the base branch: changing or removing an
    existing entry fails CI (`tools/shared-check/src/check-lock.ts`). Regenerating a hash does not get
    around this.
- Changes under `shared/user-db/` need the code owner's review (`.github/CODEOWNERS`).
- Each platform keeps its own applied-migrations bookkeeping (e.g. GRDB's `grdb_migrations` table);
  the migration files contain only application tables.

## Conventions
- IDs: lowercase UUIDs (see [`shared/ids/SPEC.md`](../ids/SPEC.md)), enforced by `CHECK` constraints.
- **Record timestamps** (`created_at`, `updated_at`, `deleted_at`): RFC 3339 **UTC** with milliseconds,
  e.g. `2026-12-15T10:33:00.000Z`.
- **Moments the user experienced** (`care_event.occurred_at`, `observation.occurred_at`): RFC 3339
  with the user's **local offset at that moment**, e.g. `2026-01-30T00:30:00+01:00`. **Never convert
  these to UTC.** The care engine uses the date as written to count days
  ([care-rules README](../care-rules/README.md) §1), so `2026-01-30T00:30:00+01:00` is 30 January,
  while its UTC form would wrongly be 29 January. A `CHECK` enforces the shape (date, time, and `Z` or `±HH:MM`).
- Dates without a time (`acquired_on`, `reminder.next_due_at`): `YYYY-MM-DD`.
- Syncable tables carry `created_at`, `updated_at`, `deleted_at` (tombstone) and `hlc`.
- `setting`, `sync_meta` and `sync_held` are device-local and never synced. The last two are the bookkeeping of [sync](../sync/SPEC.md).

## How a plant looks
`pot_colour`, `pot_shape`, `pot_decoration`, `pot_decoration_colour`, `pot_diameter_cm`, `height_cm` and `drawing` on `plant` are what someone chose
for their own plant. `NULL` means "not filled in". The names are those of [`shared/drawings/`](../drawings/README.md). An app
that does not know a name draws what it would without one. `drawing` is a scientific name, because species ids are not in
the drawing data.

## Photos
A plant has at most one photo of its own that is not deleted. If [sync](../sync/SPEC.md) brings a second one, the one with the largest `hlc` counts.
- The app makes a picture smaller before it stores it: at most 1024 pixels on the long side, as a JPEG, without the metadata
  of the camera (which can hold the place where it was taken).
- `photo_file` holds the picture. It is written with its `photo` row, and removed when the photo or its plant is deleted.
- `photo.cutout` says which part of the photo is the plant: 256 × 256 bits ([`shared/cutout/`](../cutout/README.md)). `NULL` when it has not been cut out.
- `plant.shown_as` is what the user wants to see in My plants: `NULL` for the drawing, `framed` for the photo in a frame, `cutout`
  for the plant without its background. A new photo sets `framed`; a new cut-out sets `cutout`; deleting the photo sets `NULL`. An app
  that finds `cutout` without a `photo.cutout` shows the photo in a frame.

## Reminders
A plant has at most one live reminder per `kind`. Each kind is reset by one care event type:
`water` by `watered` (and moved by `soil_wet`, see [Watering](#watering)), `fertilise` by `fertilised`, `repot` by `repotted`.

- `next_due_at` is a **local date**. It equals the local date (the first 10 characters of
  `occurred_at`) of the latest live event of the matching type, plus `interval_days`.
- For `water`, a later `soil_wet` can move it further: see [Watering](#watering).
- If there is no such event, `next_due_at` is the local date of the moment it was computed. In other words, the reminder is due now.
- Every write that adds, deletes or restores a matching care event recomputes `next_due_at` in the same transaction, and so does changing the interval. That way, undoing a logged watering also moves the due date back.
- Deleting a plant tombstones its reminders.
- A reminder is **due** when `next_due_at <= today` (local date).
- Suggested intervals when the user turns a reminder on (the user can change every one):

  | Kind | Suggestion |
  |------|------------|
  | `water` | the rhythm of the plant: see [Watering](#watering) |
  | `fertilise` | `fertilize_weeks × 7` days; no suggestion when the profile has none |
  | `repot` | `repot_interval_months × 30` days |

## Watering
How often and how much to water a plant of your own. Everything here is an estimate that only suggests: it never changes a
reminder or a rhythm by itself. The [shared vectors](../conformance/watering/watering.json) hold for every app.

- **Suggested rhythm.** The species gives the base: `water_need` `low` 14 days, `medium` 7, `high` 4. Multiply it by the light where the
  plant stands (`light_at_location`: `full_sun` 0.75, `bright_indirect` 1, `partial_shade` 1.25, `shade` 1.5) and by its size for
  its pot (`height_cm` more than 3 × `pot_diameter_cm`: 0.8; less than 1.5 ×: 1.2). Round to whole days, half up. What is
  not filled in counts as 1.
- **The rhythm that counts** is the interval of the live `water` reminder, else `water_interval_days` (what the user chose), else
  the suggestion.
- **When it wants water:** the last `watered` plus the rhythm. A `soil_wet` after the last `watered` moves this to at
  least 2 days after that `soil_wet`. `soil_wet` can be logged when the plant wants water.
- **Another rhythm** is offered from the log. Only events after `rhythm_since` count.
  - *Longer*, after `soil_wet` on two days on which water was due, before one watering or before waterings in a row: the rhythm
    × 1.2 (at least a day more), or the longest time after which the soil was still wet, and at most twice the rhythm.
  - *Shorter*, after watering twice in a row at 80% of the rhythm or sooner: the average of those two, and never less than
    2 days. Waterings on one day count as one.
  - Accepting writes `water_interval_days` and the interval of a live reminder. Accepting, declining and changing the
    interval of the reminder by hand all set `rhythm_since`.
- **Amount:** the soil in the pot is about 0.527 × 0.9 × width³ ml (width in cm). Of that, 20% for `dry_between` and 15% for the
  others, rounded to 25 ml below 100 ml and to 50 ml from there. No amount without a width, for pots over 21 cm, for
  `outdoor` plants, orchids (`Orchidaceae`, in bark) and air plants (`Tillandsia`).
- **Too dark:** the plant stands two or more steps darker than the `light` of its species.

## Another species
Someone finds out that a plant of theirs is of another species. The plant stays the same row: the app writes `species_id`, and the care
log, the checks, the photo, the pot, the name and the place stay. In the same transaction:
- `drawing` becomes `NULL`, so that the new species shows.
- `rhythm_since` becomes now: earlier waterings followed the rhythm of the wrong species, so they are no reason to offer another one.
- A live reminder whose `interval_days` equals the suggestion for the old species gets the suggestion for the new one, if there is one, and its
  `next_due_at` follows. Another number is a choice of the user and stays; so does the `water` reminder when `water_interval_days` is set.
  The suggestion for `water` is the [suggested rhythm](#watering), light and size included.

As long as the screen is open the user can go back, which puts all of this back as it was when the screen opened. A second choice counts from there too. The
[shared vectors](../conformance/watering/watering.json) (`species_change`) hold for every app.

## Plant checks
A finished check of a plant of your own is an `observation`: `symptoms` holds the one symptom, `source` is `user`, `answers` the
questions and answers in order, and `result` and `causes` what the app advised. Lists are JSON without spaces. The names are those of
[`shared/plant-db/`](../plant-db/README.md); `result` can also be `changed` or `nothing_left` (see below). A result `normal` is not kept. An
observation without a `result` is not a check. The [shared vectors](../conformance/checks/history.json) hold for every app.

- **Keeping it.** The app keeps a check when its result is shown, and a check from the guide when the plant is added. Another check for
  the same symptom on the same day replaces it, unless its `outcome` is known.
- **What the app knows already** is not asked, but shown with the result: `light` from `light_at_location` (`full_sun` is `sun`,
  `bright_indirect` `bright`, `partial_shade` `half`, `shade` `dark`); `change` is `moved` for 21 days after `moved` or `repotted`; `fed` is `season`
  after `fertilised` or `repotted` since the last 1 April; `soil` is `wet` on the day of a `soil_wet`.
- **Asking how it went.** From 14 to 60 days after the last check of a plant, as long as `outcome` is `NULL`. Not after
  `feel_soil_first` or a result without causes. `same` starts a new check for that symptom.
- **Comparing.** A cause was *tried* when a check for the same symptom in the last 120 days has the outcome `same`; of `two` causes only the
  first counts. A tried cause is left out, unless an answer in the new check shows the cause itself (wet soil for `too_wet`). If one of
  the causes that would be named was tried, the result becomes `changed` with what is left, or `nothing_left` when that is
  nothing. Of `one`, only the first cause is named and kept; the ones after it are for when the first was tried.

This changes advice only by leaving out what did not help. It never says that the advice was right.

## Rows from another device
[Sync](../sync/SPEC.md) passes rows on with the table's own column names and value formats. They are untrusted input, so an app checks every column before it stores
a row. `shared/conformance/sync/rows.json` holds rows that every app must accept, and changes that every app must refuse.
- `setting`, `sync_meta` and `sync_held` never leave the device: a copied `device_id` would make two devices share HLC identities.
- `photo.blob_key` and `observation.photo_id` do not go along: no app uses them.
- Lowercase UUIDs, enums, timestamp shapes, dates and times that exist (`acquired_on`, `next_due_at`, `rhythm_since`, `occurred_at`, with an offset of at most 18 hours), the `hlc` shape, and text of at most 2000 characters.
- `photo.cutout`, when there is one, is standard base64 of exactly 8192 bytes. The sides of a photo are at most 2048 pixels. Its picture is a JPEG of at most 2 MiB, and travels by itself.
- The lists in an observation (`symptoms`, `answers`, `causes`) are JSON text without spaces, with at most 20 names of 1 to 40 characters `a-z0-9_`, and at least one symptom.
- A missing optional column counts as `null`.

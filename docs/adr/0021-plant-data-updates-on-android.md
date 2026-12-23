# ADR 0021: The Android app fetches newer plant data itself

- **Status:** accepted
- **Date:** 2026-12-23

## Context
The Android app comes with a signed plant DB. Better care facts or plant-check advice used to reach people only with a new
app version and a review by Google. The site already serves each new plant DB.

## Decision
- **Where from:** redjeplant.nl. Next to its own manifest, the site serves `manifest.json` and `manifest.sig` exactly as
  published (`/data/plant-db/signed/`). The database itself is the file that the site uses, named after its SHA-384.
- **When:** when the app comes on the screen, at most once a day. There is no background job, so an app that is not used
  makes no requests. The requests carry nothing about the user or the device.
- **What the app checks:** the ML-DSA-65 signature, that the data version is higher than its own, the schema version, the size
  and SHA-384, and that the database fits: every plant of the recognition model is in it, and the plant check has its texts.
  After any failure the app keeps the data it has.
- **When it is used:** from the next start of the app, so the data never changes under an open screen. The download is checked
  again at every start; when it is damaged, the app goes back to the data that came with it.
- **Schema:** an app takes only the schema version it was made for (`PlantDbUpdates.SCHEMA`). Anything an installed app could
  not read, such as a new column value or a new kind of result, raises the schema version.
- **Texts travel with the data (schema v4):** a new question or cause without its words would be useless, so the texts of the
  plant check are in the database (`check_text`).
- **The release guards installed apps:** `data-release` stops when a plant disappears or loses its former name
  (`data/pipeline/compatible.py`).

## Alternatives considered
- **GitHub Releases as the source:** no change to the site, but every phone would contact GitHub, and the app would have to
  search the list of releases.
- **A daily background job (WorkManager):** fetches data for people who never open the app.
- **Use the new data at once:** the steps of an open plant check are numbers in the database, and would point somewhere else.

## Consequences
- A data release still goes live on the site, and so for the app, with the next push to `main`.
- After a schema change, older app versions keep their data until the app itself is updated.
- Not updated this way: the care rules and their texts, the drawings, the small photos and the recognition model. A new plant has
  no photo and a general drawing, and is not recognised, until the next app version.

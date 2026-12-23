# ADR 0019: The plant check ships as ready-made question routes

- **Status:** accepted
- **Date:** 2026-12-22

## Context
The plant check ("Red mij") asks what is wrong with a plant: one symptom, then at most four questions that fit that
plant, then careful advice. A sansevieria that hangs needs other questions than a peace lily that hangs. The web app
and the Android app (and later iOS) must give the same advice, and we want to be able to check all of it.

## Decision
- The knowledge lives in `data/rules/checks.toml`: how usual each cause is, which symptoms and answers fit it, and
  rules per plant group, genus or species. Each rule names its source, or says that it is our own judgement.
- The pipeline (`data/pipeline/checks.py`) picks the question that tells the most at every step, and writes the
  complete routes into `plant.db` (schema version 3). The apps only walk them.
- The numbers are hand-set weights. They decide the order of questions and causes, and are never shown to the user.
- Water advice needs a look at the soil, the roots or the plant. A test walks every route of every plant.
- Checks of your own plants are kept in the user DB. Comparing them with a new check is a small set of rules in each app
  ([user-db README](../../shared/user-db/README.md#plant-checks)) with shared test vectors: it only skips questions and leaves
  out causes, so it needs no new routes.
- The care rule that called every drooping plant thirsty after five days without water is removed.

## Alternatives considered
- **An engine in each app** (as in ADR 0005): two or three implementations of the same arithmetic, where a small
  difference gives other advice. Routes are only data.
- **Hand-written questions per plant:** 412 plants times nine symptoms is too much to write and to keep right.
- **A language model on the device:** cannot be checked beforehand, and is too heavy for many phones.

## Consequences
- `plant.db` grows from about 1.2 to 2.4 MB (0.4 to 0.9 MB compressed).
- Better advice means changing the rules and releasing new plant data, not a new app version.
- The routes are consistent and tested, but how often the advice is right is not measured yet. That needs a try-out
  on real ill plants.

# User DB schema

The local SQLite database of each device (iOS via GRDB, web via SQLite WASM). Both apps run **the
same migration files**. Rationale: [ARCHITECTURE.md §7.2](../../docs/architecture/ARCHITECTURE.md).

## Rules
- Migrations are **append-only**. Files run in lexical order, each exactly once.
- Every platform's runner enables `PRAGMA foreign_keys = ON` on every connection.
- **Never edit a migration once it is merged.** Add a new file (`0002_….sql`) and add its SHA-256 to
  [`migrations.lock.json`](migrations.lock.json). CI fails when a locked file changes.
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
- Dates without a time (`acquired_on`): `YYYY-MM-DD`.
- Syncable tables carry `created_at`, `updated_at`, `deleted_at` (tombstone) and `hlc`.
- `setting` and `sync_meta` are device-local and never synced.

# Backup file format (version 1)

A backup is one JSON document that the user saves and restores as a file. It never leaves the device
unless the user moves the file themselves. Every platform writes and reads this exact format.

```json
{
  "format": "redjeplant-export",
  "version": 1,
  "exported_at": "2026-12-16T10:33:00.000Z",
  "migrations": ["0001_init.sql", "0002_plant_look.sql", "0003_watering.sql", "0004_plant_photo.sql", "0006_plant_cutout.sql"],
  "plant": [ { "id": "…", "species_id": "…", "nickname": null, "location": null,
               "light_at_location": null, "acquired_on": null,
               "pot_colour": "lilac", "pot_shape": "belly", "pot_decoration": "face",
               "pot_diameter_cm": 15, "height_cm": 45, "drawing": null,
               "water_interval_days": null, "rhythm_since": null, "shown_as": "framed",
               "created_at": "…", "updated_at": "…", "deleted_at": null, "hlc": "…" } ],
  "care_event": [ { "id": "…", "plant_id": "…", "type": "watered",
                    "occurred_at": "2026-01-30T00:30:00+01:00", "note": null,
                    "created_at": "…", "updated_at": "…", "deleted_at": null, "hlc": "…" } ],
  "reminder": [ { "id": "…", "plant_id": "…", "kind": "water", "interval_days": 7,
                  "next_due_at": "2026-02-06",
                  "created_at": "…", "updated_at": "…", "deleted_at": null, "hlc": "…" } ],
  "photo": [ { "id": "…", "plant_id": "…", "width": 768, "height": 1024, "cutout": null, "jpeg": "/9j/4AAQ…",
               "created_at": "…", "updated_at": "…", "deleted_at": null, "hlc": "…" } ],
  "observation": []
}
```

`shared/conformance/backup/backup.json` holds a file that every platform must restore, and changes to it that every
platform must refuse.

## Writing
- Rows use the table's own column names and value formats ([README](README.md)).
- **Tombstones and `hlc` are included**, so a restore can tell which version of a row is newer.
- `migrations` lists the migrations applied to the exporting database.
- **`setting` and `sync_meta` are never exported.** They are device-local, and a copied `device_id` would make two devices share HLC identities.
- `photo.jpeg` is the picture itself (`photo_file.jpeg`) in standard base64 with padding, on one line. A deleted photo has no picture: `null`.
- `photo.cutout` is its 8192 bytes in the same base64, or `null`.
- `photo.blob_key` belongs to sync and is not exported.
- `observation` is an empty list: no app stores observations yet.

## Reading (import)
A backup file is untrusted input.
1. **Validate everything first:**
   - `format` and `version`;
   - every name in `migrations` must be known locally. Otherwise the file comes from a newer app, so refuse it;
   - every column of every row: lowercase UUIDs, enums, timestamp shapes, dates and times that exist (`acquired_on`, `next_due_at`, `rhythm_since`, `occurred_at`, with an offset of at most 18 hours), the `hlc` shape, and text at most 2000 characters;
   - every photo that is not deleted has a `jpeg`: base64 of a JPEG (it starts with `/9j/`) of at most 2 MiB, with sides of at most 2048 pixels. A picture with a deleted photo is ignored;
   - `photo.cutout`, when there is one, is base64 of exactly 8192 bytes;
   - a missing optional column counts as `null`.

   Any problem refuses the whole file, and nothing is written.
2. **Merge in one transaction**, in the order `plant`, `care_event`, `reminder`, `photo`. Per row, by `id`:
   - not stored yet → insert it;
   - stored, and the file's `hlc` is larger → replace every column;
   - otherwise → skip it. An old backup therefore never brings back a row that was deleted or changed later.

   A photo's picture is written, replaced or deleted together with its row.

   A `care_event`, `reminder` or `photo` whose plant exists in neither the file nor the database is skipped.
3. Advance the device's HLC above the largest imported `hlc`, so that the next local write sorts after the imported data.
4. Recompute `next_due_at` for live reminders, because merged care events can move them.
5. Apps that do not support observations yet skip those rows and count them as skipped.

A picture is about 200 kB, so a backup can be tens of megabytes. Apps must read files of at least 100 MB.

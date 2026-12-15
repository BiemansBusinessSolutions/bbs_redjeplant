-- 0001_init: initial user DB schema. Never edit after merge; see ../README.md.

CREATE TABLE plant (
    id                TEXT PRIMARY KEY CHECK (length(id) = 36 AND id = lower(id)),
    species_id        TEXT CHECK (species_id IS NULL OR (length(species_id) = 36 AND species_id = lower(species_id))),
    nickname          TEXT,
    location          TEXT,
    light_at_location TEXT CHECK (light_at_location IN ('full_sun', 'bright_indirect', 'partial_shade', 'shade')),
    acquired_on       TEXT,
    created_at        TEXT NOT NULL,
    updated_at        TEXT NOT NULL,
    deleted_at        TEXT,
    hlc               TEXT NOT NULL
) STRICT;

CREATE TABLE care_event (
    id          TEXT PRIMARY KEY CHECK (length(id) = 36 AND id = lower(id)),
    plant_id    TEXT NOT NULL REFERENCES plant (id),
    type        TEXT NOT NULL CHECK (type IN ('watered', 'fertilised', 'repotted', 'moved', 'pruned', 'pest_treated', 'note')),
    occurred_at TEXT NOT NULL,
    note        TEXT,
    created_at  TEXT NOT NULL,
    updated_at  TEXT NOT NULL,
    deleted_at  TEXT,
    hlc         TEXT NOT NULL
) STRICT;

CREATE TABLE photo (
    id         TEXT PRIMARY KEY CHECK (length(id) = 36 AND id = lower(id)),
    plant_id   TEXT NOT NULL REFERENCES plant (id),
    local_path TEXT NOT NULL,
    sha256     TEXT NOT NULL,
    width      INTEGER NOT NULL,
    height     INTEGER NOT NULL,
    blob_key   TEXT,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    deleted_at TEXT,
    hlc        TEXT NOT NULL
) STRICT;

CREATE TABLE observation (
    id          TEXT PRIMARY KEY CHECK (length(id) = 36 AND id = lower(id)),
    plant_id    TEXT NOT NULL REFERENCES plant (id),
    symptoms    TEXT NOT NULL CHECK (json_valid(symptoms)),
    source      TEXT NOT NULL CHECK (source IN ('user', 'photo')),
    photo_id    TEXT REFERENCES photo (id),
    occurred_at TEXT NOT NULL,
    created_at  TEXT NOT NULL,
    updated_at  TEXT NOT NULL,
    deleted_at  TEXT,
    hlc         TEXT NOT NULL
) STRICT;

CREATE TABLE reminder (
    id            TEXT PRIMARY KEY CHECK (length(id) = 36 AND id = lower(id)),
    plant_id      TEXT NOT NULL REFERENCES plant (id),
    kind          TEXT NOT NULL CHECK (kind IN ('water', 'fertilise', 'repot')),
    interval_days INTEGER NOT NULL CHECK (interval_days > 0),
    next_due_at   TEXT NOT NULL,
    created_at    TEXT NOT NULL,
    updated_at    TEXT NOT NULL,
    deleted_at    TEXT,
    hlc           TEXT NOT NULL
) STRICT;

CREATE TABLE setting (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
) STRICT;

CREATE TABLE sync_meta (
    record_id      TEXT PRIMARY KEY,
    table_name     TEXT NOT NULL,
    server_version INTEGER NOT NULL DEFAULT 0,
    dirty          INTEGER NOT NULL CHECK (dirty IN (0, 1))
) STRICT;

CREATE INDEX care_event_plant_type_time ON care_event (plant_id, type, occurred_at);
CREATE INDEX observation_plant_time ON observation (plant_id, occurred_at);
CREATE INDEX reminder_next_due ON reminder (next_due_at);

-- 0003_watering: "the soil is still wet" in the care log, and a watering rhythm of your own. Never edit after merge; see ../README.md.

-- SQLite cannot change a CHECK, so care_event is made again with one more type: soil_wet.
CREATE TABLE care_event_new (
    id          TEXT PRIMARY KEY CHECK (id GLOB '[0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f]'),
    plant_id    TEXT NOT NULL REFERENCES plant (id),
    type        TEXT NOT NULL CHECK (type IN ('watered', 'soil_wet', 'fertilised', 'repotted', 'moved', 'pruned', 'pest_treated', 'note')),
    occurred_at TEXT NOT NULL CHECK (occurred_at GLOB '[0-9][0-9][0-9][0-9]-[0-1][0-9]-[0-3][0-9]T[0-2][0-9]:[0-5][0-9]:[0-5][0-9]*Z' OR occurred_at GLOB '[0-9][0-9][0-9][0-9]-[0-1][0-9]-[0-3][0-9]T[0-2][0-9]:[0-5][0-9]:[0-5][0-9]*[+-][0-2][0-9]:[0-5][0-9]'),
    note        TEXT,
    created_at  TEXT NOT NULL,
    updated_at  TEXT NOT NULL,
    deleted_at  TEXT,
    hlc         TEXT NOT NULL
) STRICT;
INSERT INTO care_event_new (id, plant_id, type, occurred_at, note, created_at, updated_at, deleted_at, hlc)
    SELECT id, plant_id, type, occurred_at, note, created_at, updated_at, deleted_at, hlc FROM care_event;
DROP TABLE care_event;
ALTER TABLE care_event_new RENAME TO care_event;
CREATE INDEX care_event_plant_type_time ON care_event (plant_id, type, occurred_at);

-- The rhythm the user chose for a plant; NULL means "what the app suggests". A water reminder has its own interval, which wins.
ALTER TABLE plant ADD COLUMN water_interval_days INTEGER CHECK (water_interval_days BETWEEN 1 AND 3650);
-- When the user last chose or kept a rhythm (UTC). Only the care log after it counts for offering another one.
ALTER TABLE plant ADD COLUMN rhythm_since TEXT;

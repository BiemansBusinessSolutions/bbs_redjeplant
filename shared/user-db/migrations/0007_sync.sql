-- 0007_sync: the bookkeeping of sync (shared/sync/SPEC.md). Never edit after merge; see ../README.md.
-- Device-local: never exported and never synced. No app had used sync_meta before this migration.
DROP TABLE sync_meta;

CREATE TABLE sync_meta (
    record_id      TEXT PRIMARY KEY,
    table_name     TEXT NOT NULL CHECK (table_name IN ('plant', 'care_event', 'reminder', 'photo', 'observation')),
    -- The version on the server that this device knows.
    server_version INTEGER NOT NULL CHECK (server_version > 0),
    -- The hlc of that version. The row has to be pushed when its own hlc is another one.
    synced_hlc     TEXT NOT NULL,
    -- Columns of a newer app, as a JSON object. They go along with the next push.
    extra          TEXT CHECK (json_valid(extra))
) STRICT;

-- Records that cannot be stored yet: made by a newer app, or their plant is not here.
CREATE TABLE sync_held (
    -- The name of the record on the server, in hex.
    name    TEXT PRIMARY KEY,
    version INTEGER NOT NULL,
    record  TEXT NOT NULL CHECK (json_valid(record))
) STRICT;

-- 0004_plant_photo: a photo of your own plant, and what stands on the shelf. Never edit after merge; see ../README.md.
-- The picture itself lives in the database, so that it is saved, deleted and restored together with its row. No app had
-- stored a photo before this migration.

ALTER TABLE photo DROP COLUMN local_path;
ALTER TABLE photo DROP COLUMN sha256;

-- One row for every photo that is not deleted. Device-local bookkeeping: sync sends a picture as a blob of its own.
CREATE TABLE photo_file (
    photo_id TEXT PRIMARY KEY REFERENCES photo (id),
    jpeg     BLOB NOT NULL CHECK (length(jpeg) BETWEEN 4 AND 2097152 AND hex(substr(jpeg, 1, 3)) = 'FFD8FF')
) STRICT;

CREATE INDEX photo_plant ON photo (plant_id);

-- How the plant is shown in My plants: NULL is its drawing, 'framed' its photo in a frame. An app that does not know the
-- name, or has no photo of the plant, shows the drawing.
ALTER TABLE plant ADD COLUMN shown_as TEXT CHECK (shown_as NOT GLOB '*[^a-z0-9_]*' AND length(shown_as) BETWEEN 1 AND 40);

-- 0006_plant_cutout: which part of a photo is the plant. Never edit after merge; see ../README.md.
-- 256 x 256 bits, stretched over the photo (shared/cutout/README.md). NULL when the plant has not been cut out.
-- 0005 is reserved for the plant check; the two do not depend on each other.
ALTER TABLE photo ADD COLUMN cutout BLOB CHECK (length(cutout) = 8192);

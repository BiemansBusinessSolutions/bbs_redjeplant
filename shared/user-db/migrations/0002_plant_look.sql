-- 0002_plant_look: how a plant looks in My plants, and its size. Never edit after merge; see ../README.md.
-- NULL means "not filled in": the app then picks a pot itself and draws the plant at its usual size.
-- pot_colour, pot_shape and pot_decoration are names (docs/design/drawn-plants.md). An app that does not know a name
-- draws what it would without one, so a new colour does not need a migration.

ALTER TABLE plant ADD COLUMN pot_colour TEXT CHECK (pot_colour NOT GLOB '*[^a-z0-9_]*' AND length(pot_colour) BETWEEN 1 AND 40);
ALTER TABLE plant ADD COLUMN pot_shape TEXT CHECK (pot_shape NOT GLOB '*[^a-z0-9_]*' AND length(pot_shape) BETWEEN 1 AND 40);
ALTER TABLE plant ADD COLUMN pot_decoration TEXT CHECK (pot_decoration NOT GLOB '*[^a-z0-9_]*' AND length(pot_decoration) BETWEEN 1 AND 40);
-- The width of the pot at the top.
ALTER TABLE plant ADD COLUMN pot_diameter_cm INTEGER CHECK (pot_diameter_cm BETWEEN 1 AND 200);
-- The height of the plant without its pot.
ALTER TABLE plant ADD COLUMN height_cm INTEGER CHECK (height_cm BETWEEN 1 AND 1000);
-- The scientific name of the species whose drawing the user picked for this plant.
ALTER TABLE plant ADD COLUMN drawing TEXT;

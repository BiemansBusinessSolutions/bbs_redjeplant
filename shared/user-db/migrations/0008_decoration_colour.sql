-- 0008_decoration_colour: the colour of what stands on a pot. Never edit after merge; see ../README.md.
-- A name, like pot_colour. NULL means "not filled in": the app then picks one that shows on the pot.
-- The pot_decoration "face" is no longer a choice, because every pot has a face now. Rows that have it stay as they are.

ALTER TABLE plant ADD COLUMN pot_decoration_colour TEXT CHECK (pot_decoration_colour NOT GLOB '*[^a-z0-9_]*' AND length(pot_decoration_colour) BETWEEN 1 AND 40);

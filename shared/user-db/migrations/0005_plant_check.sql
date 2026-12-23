-- 0005_plant_check: what a plant check found, and how it went after it. Never edit after merge; see ../README.md.
-- One check is one observation with a result. No app had stored an observation before this migration.

-- What was asked and answered, in order: [["soil","wet"],["pest","none"]]. NULL with an observation that is not a check.
ALTER TABLE observation ADD COLUMN answers TEXT CHECK (json_valid(answers));

-- The advice that was shown: the kind of result, and its causes with the likeliest first: ["too_wet"].
ALTER TABLE observation ADD COLUMN result TEXT CHECK (result NOT GLOB '*[^a-z0-9_]*' AND length(result) BETWEEN 1 AND 40);
ALTER TABLE observation ADD COLUMN causes TEXT CHECK (json_valid(causes));

-- What the user said about it later. NULL: not asked yet.
ALTER TABLE observation ADD COLUMN outcome TEXT CHECK (outcome IN ('better', 'same', 'unknown'));

CREATE INDEX observation_plant ON observation (plant_id);

-- Plant DB schema: read-only database built by the data pipeline (data/) and shipped to both apps.
-- See README.md and docs/architecture/ARCHITECTURE.md §7.1.

CREATE TABLE db_meta (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
) STRICT;

CREATE TABLE species (
    id              TEXT PRIMARY KEY CHECK (id GLOB '[0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f]'),
    scientific_name TEXT NOT NULL,
    family          TEXT,
    wikidata_qid    TEXT,
    gbif_key        TEXT
) STRICT;

CREATE TABLE species_name (
    species_id TEXT NOT NULL REFERENCES species (id),
    lang       TEXT NOT NULL CHECK (lang IN ('nl', 'en', 'fr', 'de', 'la')),
    name       TEXT NOT NULL,
    is_primary INTEGER NOT NULL CHECK (is_primary IN (0, 1)),
    PRIMARY KEY (species_id, lang, name)
) STRICT;

-- What the plant is like, in plain text; the apps show the sections in the order of this list.
CREATE TABLE species_text (
    species_id TEXT NOT NULL REFERENCES species (id),
    lang       TEXT NOT NULL CHECK (lang IN ('nl', 'en', 'fr', 'de')),
    section    TEXT NOT NULL CHECK (section IN ('about', 'looks', 'origin', 'wild', 'name')),
    text       TEXT NOT NULL CHECK (text <> ''),
    PRIMARY KEY (species_id, lang, section)
) STRICT;

CREATE TABLE care_profile (
    species_id            TEXT PRIMARY KEY REFERENCES species (id),
    water_need            TEXT NOT NULL CHECK (water_need IN ('low', 'medium', 'high')),
    soil_moisture         TEXT NOT NULL CHECK (soil_moisture IN ('dry_between', 'slightly_moist', 'moist')),
    light                 TEXT NOT NULL CHECK (light IN ('full_sun', 'bright_indirect', 'partial_shade', 'shade')),
    temp_min_c            INTEGER,
    temp_max_c            INTEGER,
    humidity              TEXT NOT NULL CHECK (humidity IN ('low', 'medium', 'high')),
    repot_interval_months INTEGER NOT NULL CHECK (repot_interval_months > 0),
    toxicity_pets         TEXT NOT NULL CHECK (toxicity_pets IN ('none', 'mild', 'toxic', 'unknown')),
    toxicity_children     TEXT NOT NULL CHECK (toxicity_children IN ('none', 'mild', 'toxic', 'unknown')),
    category              TEXT NOT NULL CHECK (category IN ('indoor', 'outdoor', 'both')),
    hardiness             TEXT NOT NULL CHECK (hardiness IN ('hardy', 'half_hardy', 'tender')),
    difficulty            TEXT NOT NULL CHECK (difficulty IN ('easy', 'medium', 'hard')),
    confidence            TEXT NOT NULL CHECK (confidence IN ('high', 'medium', 'low')),
    fertilize_weeks       INTEGER CHECK (fertilize_weeks IS NULL OR fertilize_weeks > 0)
) STRICT;

CREATE TABLE species_alias (
    old_id     TEXT PRIMARY KEY CHECK (old_id GLOB '[0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f]'),
    species_id TEXT NOT NULL REFERENCES species (id)
) STRICT;

-- Reference photos (schema v2). Paths are absolute URL paths on the site; the files are WebP.
CREATE TABLE species_image (
    id          TEXT PRIMARY KEY CHECK (id GLOB '[0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f]'),
    species_id  TEXT NOT NULL REFERENCES species (id),
    url_path    TEXT NOT NULL,  -- detail image, long side <= 1024 px
    thumb_path  TEXT NOT NULL,  -- square thumbnail, 320 x 320 px
    width       INTEGER NOT NULL CHECK (width > 0),   -- of the detail image
    height      INTEGER NOT NULL CHECK (height > 0),
    licence     TEXT NOT NULL CHECK (licence IN ('CC0-1.0', 'CC-BY-4.0', 'CC-BY-SA-4.0', 'CC-BY-NC-SA-4.0')),
    attribution TEXT NOT NULL CHECK (attribution <> ''),
    source_url  TEXT NOT NULL,
    is_primary  INTEGER NOT NULL DEFAULT 0 CHECK (is_primary IN (0, 1))
) STRICT;

CREATE INDEX species_image_species ON species_image (species_id, is_primary);

CREATE TABLE species_embedding (
    species_id TEXT NOT NULL REFERENCES species (id),
    kind       TEXT NOT NULL,
    model      TEXT NOT NULL,
    vector     BLOB NOT NULL,
    PRIMARY KEY (species_id, kind, model)
) STRICT;

-- The plant check (schema v3): ready-made question routes. See README.md for how to walk one.
CREATE TABLE species_check (
    species_id  TEXT PRIMARY KEY REFERENCES species (id),
    plant_group TEXT NOT NULL,  -- which wording fits, for example 'cactus'
    leaf_cycle  TEXT NOT NULL CHECK (leaf_cycle IN ('evergreen', 'loses_leaves', 'dies_back', 'annual', 'summer_rest')),
    place       TEXT NOT NULL CHECK (place IN ('indoor', 'outdoor')),
    name_nl     TEXT NOT NULL,  -- as it stands in the middle of a sentence: 'vrouwentong', 'Japanse esdoorn'
    name_en     TEXT NOT NULL,
    name_fr     TEXT NOT NULL,  -- schema v5; with the word for 'your': 'ton pothos', 'ta misère'
    name_de     TEXT NOT NULL,  -- likewise, in the nominative: 'dein Efeu', 'deine Monstera'
    routes      INTEGER NOT NULL  -- plants with the same routes share them
) STRICT;

CREATE TABLE check_question (
    id      TEXT PRIMARY KEY,
    answers TEXT NOT NULL CHECK (json_valid(answers))  -- in the order of the node bodies; 'unknown' is the last
) STRICT, WITHOUT ROWID;

CREATE TABLE check_node (
    id   INTEGER PRIMARY KEY,
    body TEXT NOT NULL CHECK (json_valid(body))
) STRICT;

CREATE TABLE check_route (
    routes  INTEGER NOT NULL,
    season  TEXT NOT NULL CHECK (season IN ('growing', 'autumn', 'winter')),
    symptom TEXT NOT NULL CHECK (symptom IN ('yellow_leaves', 'drooping', 'brown_leaves', 'dull_leaves', 'small_leaves', 'leaf_drop', 'spots', 'pests', 'other')),
    node    INTEGER NOT NULL REFERENCES check_node (id),
    PRIMARY KEY (routes, season, symptom)
) STRICT, WITHOUT ROWID;

-- The words of the plant check (schema v4), from shared/i18n/checks.<lang>.json, so that they always fit the routes.
CREATE TABLE check_text (
    lang TEXT NOT NULL CHECK (lang IN ('nl', 'en', 'fr', 'de')),
    key  TEXT NOT NULL,
    text TEXT NOT NULL,
    PRIMARY KEY (lang, key)
) STRICT, WITHOUT ROWID;

CREATE TABLE provenance (
    id           TEXT PRIMARY KEY CHECK (id GLOB '[0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f]-[0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f]'),
    entity_id    TEXT NOT NULL,
    field        TEXT,
    source       TEXT NOT NULL,
    licence      TEXT NOT NULL,
    retrieved_on TEXT NOT NULL,
    url          TEXT
) STRICT;

CREATE VIRTUAL TABLE fts_species USING fts5(species_id UNINDEXED, name, tokenize = 'trigram');

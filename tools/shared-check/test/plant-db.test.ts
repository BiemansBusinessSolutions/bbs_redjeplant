import { readFileSync } from 'node:fs';
import Database from 'better-sqlite3';
import { describe, expect, it } from 'vitest';
import { sharedPath } from '../src/paths.ts';

const SPECIES_ID = '5394649a-ba7c-561d-8d8a-8a9a6e256f0b';

function openPlantDb(): Database.Database {
  const db = new Database(':memory:');
  db.pragma('foreign_keys = ON');
  db.exec(readFileSync(sharedPath('plant-db', 'schema.sql'), 'utf8'));
  return db;
}

function seedMonstera(db: Database.Database): void {
  db.prepare('INSERT INTO species (id, scientific_name, family) VALUES (?, ?, ?)').run(
    SPECIES_ID, 'Monstera deliciosa', 'Araceae');
  const insertName = db.prepare(
    'INSERT INTO species_name (species_id, lang, name, is_primary) VALUES (?, ?, ?, ?)');
  insertName.run(SPECIES_ID, 'la', 'Monstera deliciosa', 1);
  insertName.run(SPECIES_ID, 'nl', 'Gatenplant', 1);
  const insertFts = db.prepare('INSERT INTO fts_species (species_id, name) VALUES (?, ?)');
  insertFts.run(SPECIES_ID, 'Monstera deliciosa');
  insertFts.run(SPECIES_ID, 'Gatenplant');
}

const search = (db: Database.Database, query: string): string[] =>
  (db.prepare('SELECT DISTINCT species_id FROM fts_species WHERE fts_species MATCH ?').all(query) as
    { species_id: string }[]).map((r) => r.species_id);

describe('plant DB schema', () => {
  it('schema applies', () => {
    const db = openPlantDb();
    expect(db.pragma('foreign_key_check')).toEqual([]);
  });

  it('fts finds substring', () => {
    const db = openPlantDb();
    seedMonstera(db);
    expect(search(db, 'stera')).toEqual([SPECIES_ID]);
    expect(search(db, 'gatenp')).toEqual([SPECIES_ID]);
  });

  it('fts is case-insensitive', () => {
    const db = openPlantDb();
    seedMonstera(db);
    expect(search(db, 'MONSTERA')).toEqual([SPECIES_ID]);
  });

  it('rejects malformed species id of the right length', () => {
    const db = openPlantDb();
    expect(() => db.prepare('INSERT INTO species (id, scientific_name) VALUES (?, ?)')
      .run('zzzzzzzz-zzzz-zzzz-zzzz-zzzzzzzzzzzz', 'X')).toThrow(/CHECK constraint/);
  });

  it('rejects invalid light value', () => {
    const db = openPlantDb();
    seedMonstera(db);
    expect(() =>
      db.prepare(
        `INSERT INTO care_profile (species_id, water_need, soil_moisture, light, humidity,
           repot_interval_months, toxicity_pets, toxicity_children, category, hardiness, difficulty, confidence)
         VALUES (?, 'high', 'moist', 'sunny', 'medium', 12, 'mild', 'mild', 'indoor', 'tender', 'easy', 'high')`,
      ).run(SPECIES_ID),
    ).toThrow(/CHECK constraint/);
  });

  it('rejects an unknown category', () => {
    const db = openPlantDb();
    seedMonstera(db);
    expect(() =>
      db.prepare(
        `INSERT INTO care_profile (species_id, water_need, soil_moisture, light, humidity,
           repot_interval_months, toxicity_pets, toxicity_children, category, hardiness, difficulty, confidence)
         VALUES (?, 'high', 'moist', 'shade', 'medium', 12, 'mild', 'mild', 'space', 'tender', 'easy', 'high')`,
      ).run(SPECIES_ID),
    ).toThrow(/CHECK constraint/);
  });

  it('accepts a valid care profile', () => {
    const db = openPlantDb();
    seedMonstera(db);
    expect(() =>
      db.prepare(
        `INSERT INTO care_profile (species_id, water_need, soil_moisture, light, temp_min_c, temp_max_c,
           humidity, repot_interval_months, toxicity_pets, toxicity_children,
           category, hardiness, difficulty, confidence, fertilize_weeks)
         VALUES (?, 'high', 'moist', 'bright_indirect', 15, 30, 'medium', 12, 'mild', 'mild',
           'indoor', 'tender', 'easy', 'high', 4)`,
      ).run(SPECIES_ID),
    ).not.toThrow();
  });
});

import { beforeAll, describe, expect, it } from 'vitest';
import sqlite3InitModule from '@sqlite.org/sqlite-wasm';
import { getSpecies, searchSpecies } from '../src/lib/plantdb/query.ts';
import { verifyPlantDb } from '../src/lib/plantdb/verify.ts';
import type { PlantDb } from '../src/lib/plantdb/open.ts';
import { builtPlantDb, openBuiltPlantDb } from './helpers/plantdb.ts';

let db: PlantDb;
beforeAll(async () => {
  db = await openBuiltPlantDb();
}, 60_000);

describe('verifyPlantDb', () => {
  it('accepts bytes that match the manifest', async () => {
    const { bytes, manifest } = builtPlantDb();
    await expect(verifyPlantDb(bytes, manifest)).resolves.toBeUndefined();
  });

  it('rejects a changed byte', async () => {
    const { bytes, manifest } = builtPlantDb();
    const bad = bytes.slice();
    bad[100] = (bad[100] ?? 0) ^ 1;
    await expect(verifyPlantDb(bad, manifest)).rejects.toThrow(/sha-384/i);
  });

  it('rejects a wrong size', async () => {
    const { bytes, manifest } = builtPlantDb();
    await expect(verifyPlantDb(bytes.slice(1), manifest)).rejects.toThrow(/size/i);
  });
});

describe('searchSpecies', () => {
  const names = (q: string) => searchSpecies(db, q, 'nl').map((r) => r.scientificName);

  it('finds a plant by its Dutch name, with the Dutch primary name', () => {
    const [hit] = searchSpecies(db, 'vrouwentong', 'nl');
    expect(hit).toMatchObject({ scientificName: 'Dracaena trifasciata', primaryName: 'Vrouwentong' });
  });

  it('finds a plant by a former scientific name and says which name matched', () => {
    const [hit] = searchSpecies(db, 'sansevieria trifasciata', 'nl');
    expect(hit).toMatchObject({ scientificName: 'Dracaena trifasciata', matchedName: 'Sansevieria trifasciata' });
  });

  it('uses the English primary name in English', () => {
    const [hit] = searchSpecies(db, 'gatenplant', 'en');
    expect(hit?.primaryName).toBe('Swiss cheese plant');
  });

  it('ignores accents in the query', () => {
    expect(names('aloë')).toContain('Aloe vera');
    expect(names('aloe')).toContain('Aloe vera');
  });

  it('puts primary-name matches first', () => {
    expect(names('monstera')[0]).toMatch(/^Monstera /);
  });

  it('handles short queries without FTS', () => {
    expect(names('ro')).toContain('Salvia rosmarinus');
    expect(names('')).toEqual([]);
  });

  it('does not throw on FTS syntax characters', () => {
    for (const q of ['"', 'a*', 'mon-stera', 'a:b', 'NOT', '(((', "'"]) {
      expect(() => searchSpecies(db, q, 'nl')).not.toThrow();
    }
  });

  it('returns each species once', () => {
    const ids = searchSpecies(db, 'calathea', 'nl').map((r) => r.id);
    expect(new Set(ids).size).toBe(ids.length);
    expect(ids.length).toBeGreaterThanOrEqual(5);
  });
});

describe('getSpecies', () => {
  it('returns names, care profile and sources', () => {
    const [hit] = searchSpecies(db, 'vrouwentong', 'nl');
    const s = getSpecies(db, hit!.id, 'nl');
    expect(s).toMatchObject({
      scientificName: 'Dracaena trifasciata',
      family: 'Asparagaceae',
      primaryName: 'Vrouwentong',
      care: { water_need: 'low', soil_moisture: 'dry_between', toxicity_pets: 'toxic', confidence: 'high' }
    });
    expect(s?.names.la).toContain('Sansevieria trifasciata');
    expect(s?.sources.map((p) => p.source)).toContain('redjeplant-consensus');
  });

  it('returns undefined for an unknown id', () => {
    expect(getSpecies(db, '00000000-0000-5000-8000-000000000000', 'nl')).toBeUndefined();
  });
});

describe('reference photos', () => {
  it('gives search hits a thumbnail when the species has a photo', () => {
    const hits = searchSpecies(db, 'monstera', 'nl');
    const withThumb = hits.filter((h) => h.thumb);
    expect(withThumb.length).toBeGreaterThan(0);
    for (const h of withThumb) expect(h.thumb).toMatch(/^\/data\/plant-images\/inat-\d+-t\.webp$/);
  });

  it('returns the detail photo with size, licence and attribution', () => {
    const [hit] = searchSpecies(db, 'gatenplant', 'nl');
    const image = getSpecies(db, hit!.id, 'nl')?.images[0];
    expect(image).toMatchObject({
      url: expect.stringMatching(/^\/data\/plant-images\/inat-\d+-d\.webp$/),
      thumb: expect.stringMatching(/-t\.webp$/),
      licence: expect.stringMatching(/^(CC0-1\.0|CC-BY-4\.0|CC-BY-SA-4\.0)$/),
      sourceUrl: expect.stringMatching(/^https:\/\/www\.inaturalist\.org\/photos\/\d+$/)
    });
    expect(image!.attribution.length).toBeGreaterThan(0);
    expect(Math.max(image!.width, image!.height)).toBeLessThanOrEqual(1024);
  });

  it('returns the other photos of the plant after it', () => {
    const [hit] = searchSpecies(db, 'gatenplant', 'nl');
    const [, ...others] = getSpecies(db, hit!.id, 'nl')!.images;
    expect(others.length).toBeGreaterThan(2);
    for (const photo of others) {
      expect(photo.url).toMatch(/^\/data\/gallery\/inat-\d+-l\.jpe?g$/);
      expect(photo.thumb).toBe(photo.url.replace('-l.', '-m.'));
    }
    expect(new Set(others.map((p) => p.id)).size).toBe(others.length);
  });

  it('works on an older (schema v1) database without photo columns', async () => {
    const sqlite3 = await sqlite3InitModule();
    const old = new sqlite3.oo1.DB();
    old.exec(`
      CREATE TABLE species (id TEXT PRIMARY KEY, scientific_name TEXT, family TEXT, wikidata_qid TEXT, gbif_key TEXT);
      CREATE TABLE species_name (species_id TEXT, lang TEXT, name TEXT, is_primary INTEGER);
      CREATE TABLE care_profile (species_id TEXT, water_need TEXT, soil_moisture TEXT, light TEXT, temp_min_c INTEGER,
        temp_max_c INTEGER, humidity TEXT, repot_interval_months INTEGER, toxicity_pets TEXT, toxicity_children TEXT,
        category TEXT, hardiness TEXT, difficulty TEXT, confidence TEXT, fertilize_weeks INTEGER);
      CREATE TABLE provenance (id TEXT, entity_id TEXT, field TEXT, source TEXT, licence TEXT, retrieved_on TEXT, url TEXT);
      CREATE TABLE species_image (id TEXT, species_id TEXT, url_path TEXT, licence TEXT, attribution TEXT);
      CREATE VIRTUAL TABLE fts_species USING fts5(species_id UNINDEXED, name, tokenize = 'trigram');
      INSERT INTO species VALUES ('s1', 'Monstera deliciosa', 'Araceae', NULL, NULL);
      INSERT INTO species_name VALUES ('s1', 'nl', 'Gatenplant', 1);
      INSERT INTO fts_species VALUES ('s1', 'Gatenplant');`);
    const [hit] = searchSpecies(old, 'gatenplant', 'nl');
    expect(hit).toMatchObject({ id: 's1' });
    expect(hit?.thumb).toBeUndefined();
    expect(getSpecies(old, 's1', 'nl')).toMatchObject({ images: [], about: [] });
    old.close();
  });
});

describe('the description', () => {
  it('has its sections in the order of the page, in the asked language only', async () => {
    const sqlite3 = await sqlite3InitModule();
    const own = new sqlite3.oo1.DB();
    own.exec(`
      CREATE TABLE species (id TEXT PRIMARY KEY, scientific_name TEXT, family TEXT);
      CREATE TABLE species_name (species_id TEXT, lang TEXT, name TEXT, is_primary INTEGER);
      CREATE TABLE care_profile (species_id TEXT, water_need TEXT, soil_moisture TEXT, light TEXT, temp_min_c INTEGER,
        temp_max_c INTEGER, humidity TEXT, repot_interval_months INTEGER, toxicity_pets TEXT, toxicity_children TEXT,
        category TEXT, hardiness TEXT, difficulty TEXT, confidence TEXT, fertilize_weeks INTEGER);
      CREATE TABLE provenance (id TEXT, entity_id TEXT, field TEXT, source TEXT, licence TEXT, retrieved_on TEXT, url TEXT);
      CREATE TABLE species_text (species_id TEXT, lang TEXT, section TEXT, text TEXT);
      INSERT INTO species VALUES ('s1', 'Monstera deliciosa', 'Araceae');
      INSERT INTO species_text VALUES ('s1', 'nl', 'name', 'Naam'), ('s1', 'nl', 'about', 'Over'), ('s1', 'en', 'wild', 'Wild');`);
    expect(getSpecies(own, 's1', 'nl')?.about).toEqual([{ section: 'about', text: 'Over' }, { section: 'name', text: 'Naam' }]);
    expect(getSpecies(own, 's1', 'en')?.about).toEqual([{ section: 'wild', text: 'Wild' }]);
    expect(getSpecies(own, 's1', 'fr')?.about).toEqual([]);
    own.close();
  });
});

import { beforeAll, describe, expect, it } from 'vitest';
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

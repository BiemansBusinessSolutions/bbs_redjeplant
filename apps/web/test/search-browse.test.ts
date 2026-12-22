import { beforeAll, describe, expect, it } from 'vitest';
import { browseSpecies, getSpecies, searchSpecies, SPECIES_FILTERS } from '../src/lib/plantdb/query.ts';
import type { PlantDb } from '../src/lib/plantdb/open.ts';
import { parseFilters, searchHref } from '../src/lib/search/url.ts';
import { openBuiltPlantDb } from './helpers/plantdb.ts';

let db: PlantDb;
beforeAll(async () => {
  db = await openBuiltPlantDb();
}, 60_000);

describe('browseSpecies', () => {
  it('lists every species by name when there is no filter', () => {
    const all = browseSpecies(db, [], 'nl');
    expect(all.length).toBe(Number(db.selectObjects('SELECT count(*) AS n FROM species')[0]!.n));
    const names = all.map((s) => s.primaryName);
    expect(names).toEqual([...names].sort((a, b) => a.localeCompare(b, 'nl')));
  });

  it('gives each label its care facts', () => {
    const hit = browseSpecies(db, [], 'nl').find((s) => s.scientificName === 'Dracaena trifasciata')!;
    const care = getSpecies(db, hit.id, 'nl')!.care!;
    expect(hit.care).toEqual({ water_need: care.water_need, light: care.light, toxicity_pets: care.toxicity_pets });
  });

  it.each(SPECIES_FILTERS)('filter %s keeps some species and drops others', (filter) => {
    const n = browseSpecies(db, [filter], 'nl').length;
    expect(n).toBeGreaterThan(0);
    expect(n).toBeLessThan(browseSpecies(db, [], 'nl').length);
  });

  it('never lists a plant as pet-safe when its toxicity is unknown', () => {
    for (const hit of browseSpecies(db, ['petsafe'], 'nl')) expect(hit.care?.toxicity_pets).toBe('none');
  });

  it('combines filters', () => {
    for (const hit of browseSpecies(db, ['petsafe', 'dry'], 'nl')) {
      expect(hit.care).toMatchObject({ toxicity_pets: 'none', water_need: 'low' });
    }
  });
});

describe('searchSpecies with filters', () => {
  it('drops matches that fail the filter', () => {
    expect(searchSpecies(db, 'monstera', 'nl').length).toBeGreaterThan(0);
    expect(searchSpecies(db, 'monstera', 'nl', ['petsafe'])).toEqual([]);
  });
});

describe('search URL', () => {
  it('round-trips words and filters', () => {
    const url = new URL(searchHref('aloë & co', ['dry', 'easy']), 'https://example.test');
    expect(url.searchParams.get('q')).toBe('aloë & co');
    expect(parseFilters(url.searchParams.get('f'))).toEqual(['dry', 'easy']);
  });

  it('is plain without a search, and ignores unknown filters', () => {
    expect(searchHref('')).toBe('/search');
    expect(parseFilters('nope,easy,constructor')).toEqual(['easy']);
    expect(parseFilters(null)).toEqual([]);
  });
});

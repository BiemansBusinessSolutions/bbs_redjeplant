// Keeps shared/drawings/ in step with src/lib/draw/, so the native apps draw the same plants (shared/drawings/README.md).
// After a change to the drawings: pnpm --filter @rjp/web exec vitest run draw-shared -u
import { createHash } from 'node:crypto';
import { describe, expect, it } from 'vitest';
import { drawPlant, plantSpots, type Recipe } from '../src/lib/draw/plant.ts';
import { FRONT_ROW, TRIOS } from '../src/lib/search/frontRow.ts';
import { DRAWN, POTS, potFor, recipeFor } from '../src/lib/draw/species.ts';

const DIR = '../../../shared/drawings';
const PLAIN = 'Planta incognita';
const DROOPS = [0, 0.4, 0.85];
const SEEDS = ['Monstera deliciosa', '01a27998-d2ba-76e8-a28f-e7d152df59ba', '0198f3c2-7d11-7a3e-9b55-3c1f0e6a4d21', 'Ficus lyrata', 'é', ''];

/** One entry per line, so that a changed drawing is a one-line diff. */
const lines = (entries: readonly (readonly [string, unknown])[]) =>
  `{\n${entries.map(([k, v]) => `    ${JSON.stringify(k)}: ${JSON.stringify(v)}`).join(',\n')}\n  }`;
/** Every drawing on a page has its own id prefix (p0, p1, ...); in the vectors it is always `p`. */
const checksum = (svg: string) =>
  createHash('sha256').update(svg.replaceAll(/(id="|href="#|url\(#)p\d+/g, '$1p')).digest('hex').slice(0, 16);

const genera = new Map<string, string>();
for (const name of DRAWN) {
  const genus = name.split(' ')[0]!;
  if (!genera.has(genus)) genera.set(genus, name);
}

function vector(recipe: Recipe, i: number) {
  const spots = plantSpots(recipe);
  return {
    svg: DROOPS.map((droop) => checksum(drawPlant(recipe, { droop, pot: '#FF5A36', potShape: (i % 3) as 0 | 1 | 2 }))),
    spots: [spots.leafLeft, spots.leafRight, spots.lowLeft].flatMap(({ x, y }) => [Math.round(x), Math.round(y)])
  };
}

describe('shared/drawings', () => {
  it('has every recipe', async () => {
    const json = `{
  "recipes": ${lines(DRAWN.map((name) => [name, recipeFor(name).layers]))},
  "genera": ${lines([...genera])},
  "plain": ${JSON.stringify(recipeFor(PLAIN).layers)},
  "pots": ${JSON.stringify(POTS)},
  "frontRow": ${JSON.stringify(FRONT_ROW)},
  "trios": ${JSON.stringify(TRIOS)}
}
`;
    expect(JSON.parse(json).recipes[DRAWN[0]!]).toEqual(recipeFor(DRAWN[0]!).layers);
    await expect(json).toMatchFileSnapshot(`${DIR}/recipes.json`);
  });

  it('has the checksum of every drawing', async () => {
    const json = `{
  "droops": ${JSON.stringify(DROOPS)},
  "drawings": ${lines([...DRAWN, PLAIN].map((name, i) => [name, vector(recipeFor(name), i)]))},
  "pots": ${lines(SEEDS.map((seed) => [seed, potFor(seed)]))}
}
`;
    await expect(json).toMatchFileSnapshot(`${DIR.replace('drawings', 'conformance/drawings')}/drawings.json`);
  });
});

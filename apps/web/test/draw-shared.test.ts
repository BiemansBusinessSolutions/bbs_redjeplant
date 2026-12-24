// Keeps shared/drawings/ in step with src/lib/draw/, so the native apps draw the same plants (shared/drawings/README.md).
// After a change to the drawings: pnpm --filter @rjp/web exec vitest run draw-shared -u
import { createHash } from 'node:crypto';
import { describe, expect, it } from 'vitest';
import { ACTS, onPhoto, type Act } from '../src/lib/draw/life.ts';
import { n } from '../src/lib/draw/shapes.ts';
import { swings } from '../src/lib/draw/swing.ts';
import { drawPlant, plantSpots, type Recipe } from '../src/lib/draw/plant.ts';
import { DRAWN_SYMPTOMS, symptomPose, withSymptom } from '../src/lib/draw/symptoms.ts';
import { FRONT_ROW, TRIOS } from '../src/lib/search/frontRow.ts';
import type { PlantLook } from '../src/lib/userdb/repo.ts';
import { DRAWN, lookOptions, POT_COLOURS, POT_DECORATIONS, POT_SHAPES, POTS, potFor, recipeFor } from '../src/lib/draw/species.ts';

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

/** One checksum for the six drawings of a plant with something wrong, one after the other. */
const symptoms = (recipe: Recipe) =>
  checksum(DRAWN_SYMPTOMS.map((s) => drawPlant(withSymptom(recipe, s), { ...symptomPose(s), pot: '#FF5A36' })).join(''));

/** What a plant does, at a few moments that show all of it: standing, hanging over its pot, and in a pot of its own size. */
const act = (kind: Act) => Array.from({ length: 24 }, (_, i) => Math.round((ACTS[kind] * i) / 24) + 7);
const acts = (kind: Act) => ON.map((name, i) =>
  act(kind).map((ms) => checksum(drawPlant(recipeFor(name), { ...lookOptions(name, LOOKS[i * 3]!), droop: 0.6, act: { kind, ms } }))));
const photos = (kind: Act) => createHash('sha256').update(act(kind).map((ms) => {
  const { scene, up, turn, stretch } = onPhoto(kind, ms);
  return `${scene}|${n(up)}|${n(turn)}|${n(stretch * 100)}`;
}).join('')).digest('hex').slice(0, 16);

/** Somebody who scrolls down, stops, and goes back up fast: the angles of the legs of each pair, ten times a second. */
function swinging(): number[][] {
  const pairs = swings();
  const out: number[][] = [];
  for (let i = 0; i < 180; i++) {
    const speed = i < 20 ? 900 : i < 80 ? 0 : i < 95 ? -3000 : 0;
    for (const pair of pairs) pair.step(speed, 1 / 60);
    if (i % 6 === 5) out.push(pairs.flatMap((pair) => pair.legs.flat().map((v) => Math.round(v))));
  }
  return out;
}

/** What people can choose for their own plant, on an upright and on a hanging plant. Every colour, shape, decoration and size. */
const LOOKS: Omit<PlantLook, 'light' | 'shownAs'>[] = [
  ...[...Object.keys(POT_COLOURS), 'unknown'].map((potColour, i) => ({
    potColour, potShape: POT_SHAPES[i % 5] ?? null, potDecoration: POT_DECORATIONS[i % 6] ?? null, potDecorationColour: Object.keys(POT_COLOURS)[(i * 3) % 13] ?? null,
    potDiameterCm: [null, 5, 9, 12, 15, 17, 21, 25, 30, 60][i % 10]!, heightCm: [20, null, 5, 45, 90, 150, 400][i % 7]!, drawing: null
  })),
  ...POT_SHAPES.flatMap((potShape) => POT_DECORATIONS.map((potDecoration, i) => ({ potColour: 'green', potShape, potDecoration, potDecorationColour: [null, 'yellow', 'green'][i % 3]!, potDiameterCm: null, heightCm: null, drawing: null }))),
  { potColour: null, potShape: null, potDecoration: 'unknown', potDecorationColour: 'unknown', potDiameterCm: null, heightCm: null, drawing: null }
];
const ON = ['Monstera deliciosa', 'Epipremnum aureum'];

describe('shared/drawings', () => {
  it('has every recipe', async () => {
    const json = `{
  "recipes": ${lines(DRAWN.map((name) => [name, recipeFor(name).layers]))},
  "genera": ${lines([...genera])},
  "plain": ${JSON.stringify(recipeFor(PLAIN).layers)},
  "pots": ${JSON.stringify(POTS)},
  "potColours": ${JSON.stringify(POT_COLOURS)},
  "potShapes": ${JSON.stringify(POT_SHAPES)},
  "potDecorations": ${JSON.stringify(POT_DECORATIONS)},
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
  "symptoms": ${lines([...DRAWN, PLAIN].map((name) => [name, symptoms(recipeFor(name))]))},
  "pots": ${lines(SEEDS.map((seed) => [seed, potFor(seed)]))},
  "looks": [
${LOOKS.map((look) => `    ${JSON.stringify({ look, svg: ON.flatMap((name) => [0, 0.4].map((droop) => checksum(drawPlant(recipeFor(name), { ...lookOptions(name, look), droop })))) })}`).join(',\n')}
  ],
  "looksOn": ${JSON.stringify(ON)},
  "acts": ${lines((Object.keys(ACTS) as Act[]).map((kind) => [kind, { ms: act(kind), svg: acts(kind), photo: photos(kind) }]))},
  "swing": ${JSON.stringify(swinging())}
}
`;
    await expect(json).toMatchFileSnapshot(`${DIR.replace('drawings', 'conformance/drawings')}/drawings.json`);
  });
});

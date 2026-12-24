// The same plant with something wrong, for the tiles of the plant check. Works on the recipe, so every plant shows its
// own leaves going yellow. The Kotlin port (core/draw/Symptoms.kt) must give the same drawing: shared/drawings/README.md.
import type { Layer, Recipe } from './plant.ts';

/** Symptoms that change the drawing. The others (spots, pests, something else) have no drawing of their own. */
export const DRAWN_SYMPTOMS = ['yellow_leaves', 'drooping', 'brown_leaves', 'dull_leaves', 'small_leaves', 'leaf_drop'] as const;
export type DrawnSymptom = (typeof DRAWN_SYMPTOMS)[number];

const YELLOW = '#EFCB3A';
const BROWN = '#9A5B2E';
const WOOD = '#8A5A3C';
const GREY = '#A9A49A';

/** How far the plant hangs, its size next to a healthy one, and that its face is sad. */
export const symptomPose = (symptom: DrawnSymptom): { droop: number; growth: number; sad: true } =>
  ({ droop: symptom === 'drooping' ? 1 : 0, growth: symptom === 'small_leaves' ? 0.75 : 1, sad: true });

/** See-through patterns (rgb with an alpha) keep their colour: they take on that of the leaf below. */
function mix(a: string, b: string, t: number): string {
  if (!a.startsWith('#')) return a;
  const channel = (hex: string, i: number) => parseInt(hex.slice(i, i + 2), 16);
  return `#${[1, 3, 5].map((i) => Math.floor(channel(a, i) * (1 - t) + channel(b, i) * t + 0.5).toString(16).padStart(2, '0').toUpperCase()).join('')}`;
}

// A layer as plain fields: every way of growing has its own set, and a symptom changes the ones that are there.
type Fields = Record<string, unknown>;

/** Six leaves in a row, so that every other one can differ whatever the number of colours was. */
function recolour(layer: Fields, change: (colour: string, i: number) => string): void {
  const six = (colours: readonly string[]) => [0, 1, 2, 3, 4, 5].map((i) => change(colours[i % colours.length]!, i));
  if (layer.leaf) layer.leaf = (layer.leaf as unknown[]).map((part, i) => (i === 1 ? six(part as string[]) : part));
  if (layer.colours) layer.colours = six(layer.colours as string[]);
  // A cactus has no leaves: the plant itself changes, always, and not every other one.
  if (layer.grow === 'cactus') layer.colour = change(layer.colour as string, 1);
}

function scale(layer: Fields, factors: Record<string, number>): void {
  for (const [name, factor] of Object.entries(factors)) if (typeof layer[name] === 'number') layer[name] *= factor;
}

const CHANGES: Record<DrawnSymptom, (layer: Fields) => void> = {
  yellow_leaves: (layer) => recolour(layer, (c, i) => (i % 2 ? mix(c, YELLOW, layer.grow === 'cactus' ? 0.6 : 1) : c)),
  drooping: () => {},
  brown_leaves: (layer) => {
    if (layer.leaf) {
      // Leaves made of several parts have no edge to colour, so some are brown all over.
      recolour(layer, (c, i) => (i % 3 === 1 ? BROWN : c));
      layer.leaf = [...(layer.leaf as unknown[]).slice(0, 2), 'edge', BROWN];
    }
    else if (layer.grow === 'blades') Object.assign(layer, { edge: BROWN });
    else recolour(layer, (c, i) => (i % 2 ? mix(c, BROWN, layer.grow === 'cactus' ? 0.6 : 1) : c));
  },
  dull_leaves: (layer) => {
    recolour(layer, (c) => mix(c, GREY, 0.62));
    if (layer.leaf) layer.leaf = (layer.leaf as unknown[]).map((part, i) => (i === 3 ? mix(part as string, GREY, 0.62) : part));
    if (layer.back) layer.back = mix(layer.back as string, GREY, 0.62);
  },
  small_leaves: (layer) => {
    if (layer.grow === 'trunk' || layer.grow === 'centre') return;
    scale(layer, layer.colours ? { length: 0.6, width: 0.6 } : { size: 0.5, height: 0.72 });
  },
  leaf_drop: (layer) => {
    if (layer.grow === 'crown') {
      const [height, size] = [306 - (layer.y as number) + (layer.ry as number) * 0.8, layer.size as number];
      for (const name of Object.keys(layer)) if (name !== 'leaf') delete layer[name];
      Object.assign(layer, { grow: 'branches', count: 6, height, spread: 34, size, per: 1, stem: WOOD, width: 6 });
    } else if (layer.grow === 'climb') scale(layer, { gap: 3 });
    else if (layer.grow === 'rosette') layer.rings = 1;
    else if (layer.grow === 'branches') layer.per = 1;
    else if (layer.leaf || layer.colours) layer.count = 2;
    delete layer.flower;
  }
};

/** A bare plant has no flowers left either. Its crown becomes branches from the pot, which replace the trunk. */
const gone = (recipe: Recipe, { grow }: Layer): boolean =>
  grow === 'spray' || grow === 'centre' || (grow === 'trunk' && recipe.layers.some((other) => other.grow === 'crown'));

/** The recipe of a plant with this symptom. */
export function withSymptom(recipe: Recipe, symptom: DrawnSymptom): Recipe {
  return {
    layers: recipe.layers.filter((layer) => symptom !== 'leaf_drop' || !gone(recipe, layer)).map((layer) => {
      const fields: Fields = { ...layer };
      CHANGES[symptom](fields);
      return fields as unknown as Layer;
    })
  };
}

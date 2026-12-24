// Draws a whole plant as flat SVG: a pot, and one or more layers of growth in it. A plant is described by a short
// recipe (see species.ts); this file knows how each way of growing looks, and how it hangs when it is thirsty.
import { around, face, legs, momentOf, NEW_POT, REST, ROOTS, thirstLeft, type Act } from './life.ts';
import { flower, leaf, n, type FlowerShape, type LeafPattern, type LeafShape } from './shapes.ts';

/** Leaf: shape, colours (alternated between leaves), pattern and the colour of the pattern. */
export type Leaf = [shape: LeafShape, colours: readonly string[], pattern?: LeafPattern, patternColour?: string];
/** Flower: shape, main colour, second colour, heart. */
export type Flower = [shape: FlowerShape, a: string, b: string, c: string];

export type Layer =
  /** Leaves that each stand on their own stalk, straight from the pot. */
  | { grow: 'stalks'; leaf?: Leaf; flower?: Flower; count: number; height: number; spread: number; size: number; stem: string; width?: number; y?: number }
  /** Branches with leaves along them, and a flower or fruit at the end. */
  | { grow: 'branches'; leaf: Leaf; flower?: Flower; count: number; height: number; spread: number; size: number; per: number; stem: string; width?: number; bloom?: number; from?: number }
  /** Long leaves from the base or from the top of a trunk: swords, grass, straps. */
  | { grow: 'blades'; count: number; length: number; width: number; spread: number; arch: number; colours: readonly string[]; edge?: string; middle?: string; bands?: string; y?: number; blunt?: boolean; teeth?: string }
  /** Feathered leaves: palms and ferns. */
  | { grow: 'fronds'; count: number; length: number; spread: number; arch: number; colours: readonly string[]; leaflet: number; pairs: number; taper?: boolean; y?: number; wide?: number }
  /** A crown full of leaves, on a trunk or straight on the pot. */
  | { grow: 'crown'; leaf: Leaf; flower?: Flower; blooms?: number; bloom?: number; rx: number; ry: number; y: number; count: number; size: number; back: string; shape?: 'cone'; /** Length of the twigs that hang from a weeping tree. */ weep?: number }
  | { grow: 'trunk'; height: number; width: number; colour: string; braid?: string; swell?: number; lean?: number }
  /** Strands that hang over the edge of the pot. The pot gets a stool. */
  | { grow: 'trail'; leaf: Leaf; flower?: Flower; count: number; length: number; size: number; gap: number; stem: string; pairs?: boolean; bloom?: number }
  /** A climber on a frame. */
  | { grow: 'climb'; leaf: Leaf; flower?: Flower; blooms?: number; bloom?: number; height: number; size: number; gap: number; stem: string; hang?: boolean }
  /** Thick leaves around a centre: succulents. */
  | { grow: 'rosette'; leaf: Leaf; size: number; rings: number }
  /** An arching stem with flowers along the end of it. */
  | { grow: 'spray'; flower: Flower; count: number; height: number; reach: number; bloom: number; stem: string; stems?: number }
  | { grow: 'cactus'; kind: 'ball' | 'column' | 'star' | 'cluster' | 'paddles' | 'stones' | 'candle'; colour: string; dark: string; spine: string }
  /** One big flower or fruit in the middle. */
  | { grow: 'centre'; flower: Flower; size: number; y: number; stem?: string };

export interface Recipe {
  layers: readonly Layer[];
}

const rad = (a: number) => (a * Math.PI) / 180;
const X = 150;
/** Where the plant leaves the pot. The drawing is 300 by 400. */
const RIM = 306;

interface Point { x: number; y: number; a: number }
/** A bent line: starts at an angle from upright and keeps bending outwards. */
function spine(x: number, y: number, angle: number, length: number, bend: number, steps = 10): Point[] {
  const points: Point[] = [{ x, y, a: angle }];
  for (let i = 1; i <= steps; i++) {
    const a = angle + bend * (i / steps) ** 1.4;
    x += (Math.sin(rad(a)) * length) / steps;
    y -= (Math.cos(rad(a)) * length) / steps;
    points.push({ x, y, a });
  }
  return points;
}
const polyline = (points: readonly Point[]) => points.map((p, i) => `${i ? 'L' : 'M'}${n(p.x)} ${n(p.y)}`).join('');
/** A leaf-shaped ribbon around a spine. */
function ribbon(points: readonly Point[], width: number, blunt = false, scale = 1): string {
  const side = (s: number) => points.map((p, i) => {
    const t = i / (points.length - 1);
    const w = (width / 2) * scale * (blunt ? Math.min(1, (0.55 + t) * Math.min(1, (1 - t) * 4 + 0.35)) : (0.55 + 1.6 * t) * (1 - t ** 2.2));
    return `${n(p.x + s * Math.cos(rad(p.a)) * w)} ${n(p.y + s * Math.sin(rad(p.a)) * w)}`;
  });
  return `M${side(-1).join('L')}L${side(1).reverse().join('L')}z`;
}
/** How far the drawing reaches: sideways from the middle, and up from the bottom. */
const extent = { side: 0, top: 400 };
/** Where leaves are, for the lines that point at them. */
let greens: Spot[] = [];
export interface Spot { x: number; y: number }
function reach(x: number, y: number): void {
  extent.side = Math.max(extent.side, Math.abs(x - X));
  extent.top = Math.min(extent.top, y);
}
function place(id: string, x: number, y: number, r: number, s: number): string {
  reach(x + Math.sin(rad(r)) * 92 * s, y - Math.cos(rad(r)) * 92 * s);
  greens.push({ x: x + Math.sin(rad(r)) * 45 * s, y: y - Math.cos(rad(r)) * 45 * s });
  return `<use href="#${id}" transform="translate(${n(x)} ${n(y)})rotate(${n(r)})scale(${Math.round(s * 100) / 100})"/>`;
}

/** Classic with a rim, round at the bottom, square, and wide in the middle. */
export type PotShape = 0 | 1 | 2 | 3;
export type PotDecoration = 'heart' | 'star' | 'dots' | 'stripes' | 'zigzag';
export interface DrawOptions {
  /** 0 is well watered, 1 hangs over the edge. */
  droop?: number;
  pot?: string;
  potShape?: PotShape;
  /** Something on the pot, around its face. */
  decoration?: PotDecoration | undefined;
  /** Without one, or on a pot of the same colour, it gets one that shows. */
  decorationColour?: string | undefined;
  /** The face is sad when the plant hangs, and also when something else is wrong with it. */
  sad?: boolean;
  /** The size of the pot and of the plant in it; 1 is the usual size. The bottom of the pot stays where it is. */
  potScale?: number;
  growth?: number;
  /** False on a pot that already shows something else in that place. */
  face?: boolean;
  /** What happens to it now, and for how many milliseconds already. */
  act?: { kind: Act; ms: number } | undefined;
}

let drawings = 0;

/** The inside of an `<svg viewBox="0 0 300 400">`. Contains only markup made here, never anything a user typed. */
export function drawPlant(recipe: Recipe, options: DrawOptions = {}): string {
  // The size follows from the healthy plant, so a plant does not shrink or grow while it perks up.
  return draw(recipe, options, options.droop ? fit(recipe) : undefined).markup;
}

export interface PlantSpots { leafLeft: Spot; leafRight: Spot; lowLeft: Spot; potLeft: Spot; potRight: Spot }
/** Places on the drawing to point at, in the drawing's own units (300 by 400). */
export function plantSpots(recipe: Recipe): PlantSpots {
  return draw(recipe, {}, undefined).spots;
}

const fits = new WeakMap<Recipe, number>();
function fit(recipe: Recipe): number {
  const known = fits.get(recipe) ?? draw(recipe, {}, undefined).scale;
  fits.set(recipe, known);
  return known;
}

function draw(recipe: Recipe, options: DrawOptions, fixed: number | undefined): { markup: string; scale: number; spots: PlantSpots } {
  const { pot = '#FF5A36', potShape = 0, potScale = 1, growth = 1, act } = options;
  const droop = (options.droop ?? 0) * (act ? thirstLeft(act.kind, act.ms) : 1);
  const key = `p${drawings++}`;
  const defs = new Map<string, string>();
  const define = (name: string, make: (id: string) => string): string => {
    const id = `${key}${name}`;
    if (!defs.has(id)) defs.set(id, make(`${id}c`));
    return id;
  };
  let part = 0;
  const leaves = (l: Leaf) => {
    const k = part++;
    return (i: number) => {
      const c = l[1][i % l[1].length]!;
      return define(`l${k}-${i % l[1].length}`, (id) => leaf(l[0], c, l[3] ?? 'rgb(255 255 255/.3)', l[2] ?? (l[3] ? 'veins' : 'rib'), id));
    };
  };
  const bloomOf = (f: Flower) => {
    const k = part++;
    return () => define(`f${k}`, () => flower(...f));
  };

  const hanging = recipe.layers.some((l) => l.grow === 'trail');
  const rim = hanging ? RIM - 118 : RIM;
  let out = '';
  let over = '';
  extent.side = 0;
  extent.top = 400;
  greens = [];

  for (const layer of recipe.layers) {
    switch (layer.grow) {
      case 'stalks': {
        const L = layer.leaf && leaves(layer.leaf);
        const F = layer.flower && bloomOf(layer.flower);
        const order = Array.from({ length: layer.count }, (_, i) => i)
          .map((i) => ({ i, u: layer.count === 1 ? 0.06 : (2 * i) / (layer.count - 1) - 1 }))
          .sort((a, b) => Math.abs(b.u) - Math.abs(a.u));
        if (!F && layer.count >= 7) order.sort((a, b) => Number(a.i % 3 === 1) - Number(b.i % 3 === 1));
        for (const { i, u } of order) {
          const s = Math.sign(u) || 1;
          const a = u * layer.spread;
          const len = layer.height * (1 - 0.4 * Math.abs(u) ** 1.4) * (F ? [1, 0.88] : layer.count < 7 ? [1, 0.76] : [1, 0.56, 0.8])[i % (F || layer.count < 7 ? 2 : 3)]!;
          const p = spine(X + u * (layer.y === undefined ? 16 : 3), layer.y ?? rim, a, len, s * (16 + droop * 105), 8);
          const tip = p.at(-1)!;
          out += `<path d="${polyline(p)}" fill="none" stroke="${layer.stem}" stroke-width="${layer.width ?? 4}" stroke-linecap="round"/>`;
          if (L) out += place(L(i), tip.x, tip.y, tip.a + s * (6 + droop * 24), layer.size);
          if (F) out += place(F(), tip.x, tip.y, tip.a, layer.size);
        }
        break;
      }
      case 'branches': {
        const L = leaves(layer.leaf);
        const F = layer.flower && bloomOf(layer.flower);
        let tops = '';
        for (let i = 0; i < layer.count; i++) {
          const u = layer.count === 1 ? 0 : (2 * i) / (layer.count - 1) - 1;
          const s = Math.sign(u) || (i % 2 ? 1 : -1);
          const len = layer.height * (1 - 0.3 * Math.abs(u) ** 1.6) * (i % 2 ? 0.8 : 1);
          const p = spine(X + u * 24, rim, u * layer.spread, len, s * (8 + droop * 100), 12);
          out += `<path d="${polyline(p)}" fill="none" stroke="${layer.stem}" stroke-width="${layer.width ?? 4}" stroke-linecap="round" stroke-linejoin="round"/>`;
          const from = layer.from ?? 0.22;
          for (let j = 0; j < layer.per; j++) {
            const t = from + ((1 - from) * j) / layer.per;
            const q = p[Math.min(p.length - 1, Math.round(t * (p.length - 1)))]!;
            const side = j % 2 ? 1 : -1;
            out += place(L(i + j), q.x, q.y, q.a + side * (58 - 20 * t) + s * droop * 40, layer.size * (1.05 - 0.3 * t));
          }
          const tip = p.at(-1)!;
          if (F) tops += place(F(), tip.x, tip.y, tip.a, layer.bloom ?? 0.5);
          else out += place(L(i), tip.x, tip.y, tip.a, layer.size * 0.85);
        }
        out += tops;
        break;
      }
      case 'blades': {
        const order = Array.from({ length: layer.count }, (_, i) => (layer.count === 1 ? 0 : (2 * i) / (layer.count - 1) - 1))
          .map((u, i) => ({ u, i })).sort((a, b) => Math.abs(b.u) - Math.abs(a.u));
        for (const { u, i } of order) {
          const s = Math.sign(u) || 1;
          const len = layer.length * (1 - 0.3 * Math.abs(u) ** 1.5) * (i % 2 ? 0.84 : 1);
          const p = spine(X + u * (layer.y === undefined ? Math.min(34, layer.width * layer.count * 0.16) : 3), layer.y ?? rim, u * layer.spread, len,
            s * (layer.arch * (0.4 + 0.6 * Math.abs(u)) + droop * (layer.arch > 30 ? 60 : 44)), 12);
          for (const q of p) reach(q.x, q.y);
          greens.push(p[Math.round(p.length * 0.6)]!);
          const c = layer.colours[i % layer.colours.length]!;
          if (layer.teeth) out += `<path d="${ribbon(p, layer.width + 7, layer.blunt)}" fill="none" stroke="${layer.teeth}" stroke-width="3" stroke-dasharray="3 8"/>`;
          out += `<path d="${ribbon(p, layer.width, layer.blunt)}" fill="${layer.edge ?? c}"/>`;
          if (layer.edge) out += `<path d="${ribbon(p, layer.width, layer.blunt, 0.68)}" fill="${c}"/>`;
          if (layer.middle) out += `<path d="${ribbon(p, layer.width, layer.blunt, 0.34)}" fill="${layer.middle}"/>`;
          if (layer.bands) {
            const inner = layer.edge ? 0.66 : 0.92;
            const dense = spine(p[0]!.x, p[0]!.y, p[0]!.a, len, p.at(-1)!.a - p[0]!.a, Math.round(len / 15));
            let d = '';
            for (let j = 1; j < dense.length - 1; j++) {
              const q = dense[j]!;
              const t = j / (dense.length - 1);
              const w = (layer.width / 2) * inner * (layer.blunt ? 0.95 : (0.55 + 1.6 * t) * (1 - t ** 2.2)) - 1.5;
              if (w < 2) continue;
              const cx = Math.cos(rad(q.a)), sy = Math.sin(rad(q.a));
              const lift = j % 2 ? 5 : -4;
              d += `M${n(q.x - cx * w)} ${n(q.y - sy * w)}Q${n(q.x - cx * w * 0.4)} ${n(q.y - sy * w * 0.4 - lift)} ${n(q.x)} ${n(q.y)}T${n(q.x + cx * w)} ${n(q.y + sy * w)}`;
            }
            out += `<path d="${d}" fill="none" stroke="${layer.bands}" stroke-width="4.5"/>`;
          }
        }
        break;
      }
      case 'fronds': {
        const order = Array.from({ length: layer.count }, (_, i) => (layer.count === 1 ? 0 : (2 * i) / (layer.count - 1) - 1))
          .map((u, i) => ({ u, i })).sort((a, b) => Math.abs(b.u) - Math.abs(a.u));
        for (const { u, i } of order) {
          const s = Math.sign(u) || 1;
          const len = layer.length * (1 - 0.22 * Math.abs(u)) * (i % 2 ? 0.86 : 1);
          const p = spine(X + u * (layer.y === undefined ? 18 : 2), layer.y ?? rim, u * layer.spread, len, s * (layer.arch * (0.35 + 0.65 * Math.abs(u)) + droop * 62), layer.pairs + 3);
          for (const q of p) reach(q.x, q.y);
          greens.push(p[Math.round(p.length * 0.6)]!);
          const c = layer.colours[i % layer.colours.length]!;
          let d = '';
          for (let j = 3; j < p.length; j++) {
            const t = (j - 3) / layer.pairs;
            const l = layer.leaflet * (layer.taper ? Math.sin(Math.PI * (0.22 + 0.74 * t)) : 1 - 0.42 * t);
            const w = layer.wide ?? 6;
            const q = p[j]!;
            for (const side of [-1, 1]) {
              const a = q.a + side * (72 - 34 * t) + s * droop * 30;
              const dx = Math.sin(rad(a)) * l, dy = -Math.cos(rad(a)) * l;
              const nx = Math.cos(rad(a)) * w, ny = Math.sin(rad(a)) * w;
              d += `M${n(q.x)} ${n(q.y)}q${n(dx * 0.4 - nx)} ${n(dy * 0.4 - ny)} ${n(dx)} ${n(dy)}q${n(-dx * 0.6 + nx)} ${n(-dy * 0.6 + ny)} ${n(-dx)} ${n(-dy)}`;
            }
          }
          out += `<path d="${polyline(p)}" fill="none" stroke="${c}" stroke-width="3.5" stroke-linecap="round"/><path d="${d}" fill="${c}"/>`;
        }
        break;
      }
      case 'crown': {
        const L = leaves(layer.leaf);
        const F = layer.flower && bloomOf(layer.flower);
        const rx = layer.rx, ry = layer.ry * (1 - droop * 0.12), cy = layer.y + droop * layer.ry * 0.2;
        const cone = layer.shape === 'cone';
        out += cone
          ? `<path d="M${X} ${n(cy - ry)}C${n(X + rx * 0.62)} ${n(cy - ry * 0.3)} ${n(X + rx * 1.15)} ${n(cy + ry * 0.7)} ${n(X + rx * 0.7)} ${n(cy + ry)}H${n(X - rx * 0.7)}C${n(X - rx * 1.15)} ${n(cy + ry * 0.7)} ${n(X - rx * 0.62)} ${n(cy - ry * 0.3)} ${X} ${n(cy - ry)}z" fill="${layer.back}"/>`
          : `<ellipse cx="${X}" cy="${n(cy)}" rx="${n(rx * 0.93)}" ry="${n(ry * 0.93)}" fill="${layer.back}"/>`;
        if (layer.weep) for (let i = 0; i < 17; i++) {
          const u = i / 8 - 1;
          const p = spine(X + u * rx * 0.86, cy - ry * 0.2, 180 - u * 22, layer.weep * (i % 2 ? 0.82 : 1) * (1 - 0.12 * u * u), u * 22);
          for (const q of p) reach(q.x, q.y);
          out += `<path d="${ribbon(p, rx * 0.2)}" fill="${layer.leaf[1][i % layer.leaf[1].length]}"/>`;
        }
        const spot = (i: number, count: number, reach: number) => {
          const d = Math.sqrt((i + 0.5) / count) * reach;
          const a = i * 2.39996;
          const y = Math.sin(a) * d;
          const w = cone ? 0.2 + 0.8 * ((y + 1) / 2) ** 0.85 : 1;
          return { x: X + Math.cos(a) * d * rx * w, y: cy + y * ry, d, a };
        };
        // From the edge to the middle, so the middle lies on top.
        for (let i = layer.count - 1; i >= 0; i--) {
          const q = spot(i, layer.count, 0.94);
          const out_ = (Math.atan2(q.x - X, -(q.y - cy - ry * 0.5)) * 180) / Math.PI;
          out += place(L(i), q.x, q.y, out_ * (1 + droop * 0.5) + (i % 3 - 1) * 16, layer.size);
        }
        if (F) for (let i = 0; i < (layer.blooms ?? 6); i++) {
          const q = spot(i, layer.blooms ?? 6, 0.86);
          out += place(F(), q.x, q.y, (q.x - X) * 0.25 + droop * (q.x - X) * 0.5, layer.bloom ?? 0.3);
        }
        break;
      }
      case 'trunk': {
        const w = layer.width / 2, top = rim - layer.height, lean = layer.lean ?? 0;
        if (layer.braid) {
          for (const [phase, c] of [[0, layer.colour], [2.1, layer.braid], [4.2, layer.colour]] as const) {
            let d = '';
            for (let j = 0; j <= 24; j++) d += `${j ? 'L' : 'M'}${n(X + Math.sin(j * 0.62 + phase) * w * 0.8)} ${n(rim + 8 - (j / 24) * (layer.height + 8))}`;
            out += `<path d="${d}" fill="none" stroke="${c}" stroke-width="${n(w)}" stroke-linecap="round" stroke-linejoin="round"/>`;
          }
        } else if (layer.swell) {
          const b = layer.swell;
          out += `<path d="M${X - b} ${rim}C${X - b * 1.1} ${rim - b * 1.1} ${X - w} ${rim - b * 1.1} ${X - w * 0.7} ${top}H${X + w * 0.7}C${X + w} ${rim - b * 1.1} ${X + b * 1.1} ${rim - b * 1.1} ${X + b} ${rim}z" fill="${layer.colour}"/>`;
        } else {
          out += `<path d="M${X - w} ${rim}Q${n(X - w + lean)} ${rim - layer.height / 2} ${n(X - w * 0.7)} ${top}H${n(X + w * 0.7)}Q${n(X + w + lean)} ${rim - layer.height / 2} ${X + w} ${rim}z" fill="${layer.colour}"/>`;
        }
        break;
      }
      case 'trail': {
        const L = leaves(layer.leaf);
        const F = layer.flower && bloomOf(layer.flower);
        for (let i = 0; i < layer.count; i++) {
          const u = layer.count === 1 ? 0 : (2 * i) / (layer.count - 1) - 1;
          const s = Math.sign(u) || 1;
          // Beside the pot, so that its face can be seen.
          const reach = 58 + Math.abs(u) * 40;
          const len = layer.length * (0.62 + 0.38 * Math.abs(Math.sin(i * 2.3 + 1)));
          const x0 = X + u * 26;
          const lift = (30 + 22 * (1 - Math.abs(u))) * (1 - droop * 0.75);
          const x1 = X + s * reach + u * 4;
          // Up out of the pot, over the rim, straight down.
          const q = (t: number): Point => {
            if (t < 0.3) {
              const k = t / 0.3;
              const x = x0 + (x1 - x0) * k ** 1.2;
              return { x, y: rim + 4 - Math.sin(Math.PI * k * 0.86) * lift, a: 0 };
            }
            const k = (t - 0.3) / 0.7;
            const y0 = rim + 4 - Math.sin(Math.PI * 0.86) * lift;
            return { x: x1 + Math.sin(k * 4 + i) * 5 * k * (1 - droop * 0.8), y: y0 + len * k, a: 0 };
          };
          const steps = Math.max(8, Math.round((len + 60) / layer.gap));
          const p = Array.from({ length: steps + 1 }, (_, j) => q(j / steps));
          for (let j = 0; j < p.length; j++) {
            const a = p[Math.max(0, j - 1)]!, b = p[Math.min(p.length - 1, j + 1)]!;
            p[j]!.a = (Math.atan2(b.x - a.x, -(b.y - a.y)) * 180) / Math.PI;
          }
          let strand = `<path d="${polyline(p)}" fill="none" stroke="${layer.stem}" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/>`;
          for (let j = 1; j < p.length; j++) {
            const w = p[j]!;
            const size = layer.size * (1.05 - 0.3 * (j / p.length));
            for (const side of layer.pairs ? [-1, 1] : [j % 2 ? 1 : -1]) strand += place(L(i + j), w.x, w.y, w.a + side * (62 - droop * 34), size);
          }
          if (F) for (const j of [Math.round(steps * 0.5), steps]) strand += place(F(), p[j]!.x, p[j]!.y, layer.flower![0] === 'ball' ? 180 : p[j]!.a, layer.bloom ?? 0.3);
          over += strand;
        }
        break;
      }
      case 'climb': {
        const L = leaves(layer.leaf);
        const F = layer.flower && bloomOf(layer.flower);
        const top = rim - layer.height;
        out += `<path d="M${X - 40} ${rim}L${X - 52} ${top}M${X + 40} ${rim}L${X + 52} ${top}M${X} ${rim}V${top - 10}M${X - 45} ${n(rim - layer.height * 0.35)}H${X + 45}M${X - 49} ${n(rim - layer.height * 0.7)}H${X + 49}" fill="none" stroke="#B98A5E" stroke-width="5" stroke-linecap="round"/>`;
        const spots: Point[] = [];
        for (const phase of [0, Math.PI]) {
          const steps = Math.round((layer.height * 1.5) / layer.gap);
          const p: Point[] = Array.from({ length: steps + 1 }, (_, j) => ({ x: X + Math.sin(phase + j * (7.2 / steps)) * (34 + 20 * (j / steps)), y: rim - (layer.height + 6) * (j / steps), a: 0 }));
          out += `<path d="${polyline(p)}" fill="none" stroke="${layer.stem}" stroke-width="4" stroke-linecap="round" stroke-linejoin="round"/>`;
          p.slice(1).forEach((q, j) => {
            const side = q.x + (j % 2 ? 9 : -9) > X ? 1 : -1;
            out += place(L(j), q.x, q.y, side * (52 + (j % 3) * 17 + droop * 62), layer.size * (1.05 - 0.25 * (j / steps)));
            spots.push(q);
          });
        }
        if (F) for (let i = 0; i < (layer.blooms ?? 6); i++) {
          const q = spots[Math.floor(((i + 0.6) * spots.length) / (layer.blooms ?? 6)) % spots.length]!;
          const side = q.x > X ? 1 : -1;
          out += place(F(), q.x + side * 14, q.y, layer.hang ? 180 : side * (18 + droop * 60), layer.bloom ?? 0.4);
        }
        break;
      }
      case 'rosette': {
        const L = leaves(layer.leaf);
        for (let r = layer.rings; r >= 1; r--) {
          const count = r * 2 + 3;
          const reach = Math.min(96, 30 + r * 22);
          for (let i = 0; i < count; i++) {
            const u = (2 * i) / (count - 1) - 1;
            out += place(L(r + i), X + u * r * 5, rim + 4 - (layer.rings - r) * layer.size * 13, u * reach + Math.sign(u) * droop * 22, layer.size * (0.55 + 0.45 * (r / layer.rings)));
          }
        }
        break;
      }
      case 'spray': {
        const F = bloomOf(layer.flower);
        for (let k = 0; k < (layer.stems ?? 1); k++) {
          const s = k % 2 ? -1 : 1;
          const p = spine(X + s * 6, rim, s * 4, layer.height * (k > 1 ? 0.8 : 1), s * (layer.reach + droop * 60), 16);
          out += `<path d="${polyline(p)}" fill="none" stroke="${layer.stem}" stroke-width="4" stroke-linecap="round"/>`;
          for (let i = 0; i < layer.count; i++) {
            const q = p[Math.round(16 - (i * 9.5) / layer.count)]!;
            const side = i % 2 ? 1 : -1;
            out += place(F(), q.x + side * layer.bloom * 22 * Math.cos(rad(q.a)), q.y + side * layer.bloom * 22 * Math.sin(rad(q.a)) + 4, s * 10 + droop * 40 * s, layer.bloom * (0.72 + (0.28 * i) / layer.count));
          }
        }
        break;
      }
      case 'centre': {
        if (layer.stem) out += `<path d="M${X} ${rim}V${rim - layer.y}" stroke="${layer.stem}" stroke-width="7" stroke-linecap="round"/>`;
        out += place(bloomOf(layer.flower)(), X, rim - layer.y, droop * 26, layer.size);
        break;
      }
      case 'cactus': {
        out += cactus(layer, rim, droop);
        const high = { ball: 104, star: 96, column: 200, candle: 190 }[layer.kind as string];
        greens.push(...(high ? [{ x: X - 8, y: rim - high }, { x: X - 22, y: rim - high * 0.5 }, { x: X + 22, y: rim - high * 0.6 }]
          : [{ x: X - 66, y: rim - 182 }, { x: X - 40, y: rim - 116 }, { x: X + 52, y: rim - 122 }]));
        break;
      }
    }
  }

  const usual = hanging ? 72 : 90;
  const bottom = rim + usual;
  const scale = fixed ?? Math.min(1, 146 / extent.side, (rim - 6) / Math.max(1, rim - extent.top));
  const ink = inkOn(pot);
  /** A pot of this size, and where the plant is in it. */
  const potOf = (potScale: number) => {
    const w = (hanging ? 92 : 112) * potScale;
    const h = usual * potScale;
    const y = bottom - h;
    const body = potShape === 1
      ? `<path d="M${n(X - w / 2)} ${n(y)}h${n(w)}v${n(h * 0.45)}a${n(w / 2)} ${n(h * 0.55)} 0 0 1 ${n(-w)} 0z" fill="${pot}"/>`
      : potShape === 2
        ? `<rect x="${n(X - w / 2)}" y="${n(y)}" width="${n(w)}" height="${n(h)}" rx="7" fill="${pot}"/>`
        : potShape === 3
          ? `<path d="M${n(X - w * 0.42)} ${n(y)}h${n(w * 0.84)}c${n(w * 0.22)} ${n(h * 0.35)} ${n(w * 0.12)} ${n(h * 0.8)} ${n(-w * 0.14)} ${n(h)}h${n(-w * 0.56)}c${n(-w * 0.26)} ${n(-h * 0.2)} ${n(-w * 0.36)} ${n(-h * 0.65)} ${n(-w * 0.14)} ${n(-h)}z" fill="${pot}"/>`
          : `<path d="M${n(X - w / 2)} ${n(y + 6 * potScale)}h${n(w)}l${n(-w * 0.13)} ${n(h - 6 * potScale)}h${n(-w * 0.74)}z" fill="${pot}"/>`;
    const edge = potShape === 0 ? `<rect x="${n(X - w * 0.55)}" y="${n(y - 2 * potScale)}" width="${n(w * 1.1)}" height="${n(19 * potScale)}" rx="4" fill="${pot}"/>` : '';
    const middle = y + h * (potShape === 0 ? 0.6 : potShape === 1 ? 0.42 : 0.52);
    const { decoration } = options;
    const colour = decorationColour(pot, options.decorationColour);
    const picture = decoration && `<clipPath id="${key}pot">${body}</clipPath><g clip-path="url(#${key}pot)"><g transform="translate(${X} ${n(middle)})scale(${s3(w / 112)})">${decorate(decoration, colour)}</g></g>`;
    // A larger pot starts higher, which leaves less room above it.
    return { markup: `${body}${edge}${picture ?? ''}`, y, middle, unit: w / 112, size: scale * Math.min(growth, (y - 6) / (rim - 6)) };
  };
  const now = act && momentOf(act.kind, act.ms);
  const first = potOf(potScale);
  const second = now?.renewed || now?.settled ? potOf(potScale * NEW_POT) : first;
  const mix = (a: number, b: number) => a + (b - a) * (now?.settled ?? 0);
  const [y, unit, size] = [mix(first.y, second.y), mix(first.unit, second.unit), mix(first.size, second.size)];
  const up = (now?.lift ?? 0) * LIFT;
  // In the air the plant swings around its roots, face and all.
  const turned = now?.lift ? `<g transform="translate(0 ${n(-up)})rotate(${n(now.swing)} ${X} ${n(y)})">` : '';
  const inAir = (inner: string) => (turned && inner ? `${turned}${inner}</g>` : inner);
  const pose = now?.lean || (now && now.stretch !== 1) ? `rotate(${n(now.lean)})scale(${s3(size * (2 - now.stretch))} ${s3(size * now.stretch)})` : `scale(${s3(size)})`;
  const sized = (inner: string) => inner && inAir(`<g class="growth"><g transform="translate(${X} ${n(y)})${pose}translate(${-X} ${-rim})">${inner}</g></g>`);
  const bare = recipe.layers.length === 0;
  const thePot = now?.renewed ? second : first;
  const potPath = now && now.pot !== 1 ? (now.pot > 0 ? `<g transform="translate(${X} ${n(bottom)})scale(${s3(now.pot)})translate(${-X} ${n(-bottom)})">${thePot.markup}</g>` : '') : thePot.markup;
  const roots = now?.lift ? inAir(`${legs(X, y + 48 * unit, 17 * unit, unit, now.legs)}<g transform="translate(${X} ${n(y)})scale(${s3(unit)})">${ROOTS}</g>`) : '';
  const hips = { y: y + usual * 0.79 * (unit / (hanging ? 92 / 112 : 1)), apart: 29 * unit };
  const sitting = bare || now?.lift ? '' : legs(X, hips.y, hips.apart, unit, now?.legs ?? REST, now?.out ?? 1);
  // On the roots the face sits a little higher than on the pot.
  const low = mix(first.middle, second.middle);
  const faceY = low + (y + 22 * unit - low) * (now?.lift ?? 0);
  const look = options.face === false ? '' : inAir(`<g class="face" transform="translate(${X} ${n(faceY)})scale(${s3(unit)})">${face(now?.mood ?? (options.sad || droop > 0.2 ? 'sad' : 'smile'), now && now.lift > 0.5 ? '#FFF3E0' : ink, now?.lookX, now?.lookY)}</g>`);
  const stool = hanging ? `<path d="M${X - 48} ${rim + usual + 4}H${X + 48}M${X - 34} ${rim + usual + 6}L${X - 46} 396M${X + 34} ${rim + usual + 6}L${X + 46} 396" stroke="currentColor" stroke-width="8" stroke-linecap="round" fill="none"/>` : '';
  const onPage = (g: Spot) => ({ x: X + (g.x - X) * size, y: y + (g.y - rim) * size });
  let scene = '';
  if (act) {
    const leaves = (greens.length ? greens : [{ x: X - 26, y: rim - 58 }, { x: X + 26, y: rim - 40 }]).map(onPage);
    // The outermost leaves in four directions, away from each other.
    const ends: Spot[] = [];
    for (const a of [-52, 52, -16, 16]) {
      const free = leaves.filter((q) => ends.every((p) => Math.abs(p.x - q.x) > 24));
      if (free.length) ends.push(free.reduce((p, q) => (far(q, a, y) > far(p, a, y) ? q : p)));
    }
    ends.sort((p, q) => p.x - q.x);
    scene = around(act.kind, act.ms, { top: y, face: faceY, size: unit, leaves, ends });
  }
  const markup = `<defs>${[...defs].map(([id, inner]) => `<g id="${id}">${inner}</g>`).join('')}</defs>${stool}${sized(out)}${roots}${potPath}${sized(over)}${sitting}${look}${scene}`;
  // Three things to point at: a leaf high on the left, one on the right, one on the left; and the pot.
  if (!greens.length) greens = [{ x: X - 26, y: rim - 58 }, { x: X + 26, y: rim - 40 }];
  const seen = greens.map((g) => ({ x: X + (g.x - X) * scale, y: rim + (g.y - rim) * scale }));
  const best = (score: (g: Spot) => number) => seen.reduce((a, b) => (score(b) > score(a) ? b : a));
  const spots: PlantSpots = {
    leafLeft: best((g) => -g.x * 0.7 - g.y - (g.x > X ? 60 : 0)),
    leafRight: best((g) => g.x * 0.7 - g.y - (g.x < X ? 60 : 0)),
    lowLeft: best((g) => -Math.abs(g.x - (X - 45)) - Math.abs(g.y - (rim - 70))),
    potLeft: { x: X - (hanging ? 36 : 44), y: rim + 34 },
    potRight: { x: X + (hanging ? 36 : 44), y: rim + 34 }
  };
  return { markup, scale, spots };
}

/** How far a plant is lifted out of its pot. */
const LIFT = 104;
const s3 = (v: number) => Math.round(v * 1000) / 1000;
/** How far a leaf is from the top of the pot, in this direction from upright. */
const far = (p: Spot, angle: number, top: number) => (p.x - X) * Math.sin(rad(angle)) - (p.y - top) * Math.cos(rad(angle));

/** Dark on a light pot, light on a dark one. */
const inkOn = (pot: string) => (brightness(pot) < 128 ? '#FFF3E0' : '#2A1240');

/** From 0 for black to 255 for white. */
function brightness(colour: string): number {
  const [r, g, b] = [1, 3, 5].map((i) => parseInt(colour.slice(i, i + 2), 16)) as [number, number, number];
  return (299 * r + 587 * g + 114 * b) / 1000;
}

/** The colour of what stands on this pot. Without a choice, or when it would not show, another one than the face has. */
export function decorationColour(pot: string, chosen?: string): string {
  if (chosen && chosen !== pot) return chosen;
  const light = brightness(pot);
  return light < 128 ? '#FFC933' : light < 190 ? '#F3E3C8' : '#FF5A36';
}

/** What stands on a pot of 112 wide, around its face. */
function decorate(kind: PotDecoration, colour: string): string {
  const line = (d: string, width: number) => `<path d="${d}" stroke="${colour}" stroke-width="${width}" stroke-linecap="round" fill="none"/>`;
  /** Large ones beside the face, small ones above it. */
  const strewn = (d: string, extra = '') => [[-37, -4, -14, 0.56], [37, -4, 14, 0.56], [-20, -26, 8, 0.42], [20, -26, -8, 0.42], [0, -29, 0, 0.32]]
    .map(([x, y, turn, size]) => `<path d="${d}" transform="translate(${x} ${y})rotate(${turn})scale(${size})" fill="${colour}"${extra}/>`).join('');
  switch (kind) {
    case 'heart': return strewn('M0 20C-26 2 -20 -16 -9 -16C-3 -16 0 -11 0 -8C0 -11 3 -16 9 -16C20 -16 26 2 0 20z');
    case 'star': return strewn('M0 -21L5.3 -7.3L20 -6.5L8.6 2.8L12.3 17L0 9L-12.3 17L-8.6 2.8L-20 -6.5L-5.3 -7.3z', ` stroke="${colour}" stroke-width="3" stroke-linejoin="round"`);
    case 'dots': return [[-44, -26], [-22, -26], [0, -26], [22, -26], [44, -26], [-38, -9], [38, -9], [-38, 11], [38, 11], [-11, 31], [11, 31]]
      .map(([x, y]) => `<circle cx="${x}" cy="${y}" r="5" fill="${colour}"/>`).join('');
    case 'stripes': return line('M-64 -24H64M-64 31H64', 7);
    case 'zigzag': return `<path d="M-72 -18l12 -12l12 12l12 -12l12 12l12 -12l12 12l12 -12l12 12l12 -12l12 12l12 -12l12 12M-72 36l12 -10l12 10l12 -10l12 10l12 -10l12 10l12 -10l12 10l12 -10l12 10l12 -10l12 10" stroke="${colour}" stroke-width="5" stroke-linejoin="round" fill="none"/>`;
  }
}

function cactus({ kind, colour, dark, spine: thorn }: Extract<Layer, { grow: 'cactus' }>, rim: number, droop: number): string {
  const thin = 1 - droop * 0.16;
  const thorns = (d: string) => `<path d="${d}" stroke="${thorn}" stroke-width="2.6" stroke-linecap="round" fill="none"/>`;
  const column = (x: number, w: number, h: number, base = rim) => {
    const hw = (w / 2) * thin;
    let ribs = '', spines = '';
    for (const u of [-0.5, 0, 0.5]) {
      ribs += `M${n(x + u * hw * 1.1)} ${base}V${n(base - h + 14 + Math.abs(u) * 14)}`;
      for (let y = 16; y < h - 16; y += 22) spines += `M${n(x + u * hw * 1.1 - 5)} ${n(base - y - 4)}l5 4l5-4`;
    }
    return `<path d="M${n(x - hw)} ${base}V${n(base - h + hw)}a${n(hw)} ${n(hw)} 0 0 1 ${n(2 * hw)} 0V${base}z" fill="${colour}"/><path d="${ribs}" stroke="${dark}" stroke-width="5" stroke-linecap="round" fill="none"/>${thorns(spines)}`;
  };
  const ball = (cx: number, cy: number, r: number) => {
    const rx = r * thin;
    let ribs = '', spines = '';
    for (const u of [-0.72, -0.38, 0, 0.38, 0.72]) {
      ribs += `M${n(cx)} ${n(cy - r)}Q${n(cx + u * rx * 1.9)} ${n(cy)} ${n(cx + u * rx * 0.6)} ${n(cy + r)}`;
      for (const v of [-0.6, -0.25, 0.1, 0.45]) {
        const x = cx + u * rx * Math.cos(v * 1.1) * 1.06, y = cy + v * r;
        spines += `M${n(x - 6)} ${n(y - 6)}l6 6l6-6M${n(x)} ${n(y - 8)}v8`;
      }
    }
    return `<ellipse cx="${n(cx)}" cy="${n(cy)}" rx="${n(rx)}" ry="${n(r)}" fill="${colour}"/><path d="${ribs}" stroke="${dark}" stroke-width="4" fill="none"/>${thorns(spines)}`;
  };
  switch (kind) {
    case 'ball': return ball(X, rim - 66, 80);
    case 'column': return column(X - 34, 40, 130) + column(X + 36, 36, 96) + column(X, 58, 236);
    case 'candle': return [[-46, 26, 120], [46, 26, 142], [-24, 30, 206], [25, 28, 178], [0, 32, 258]].map(([dx, w, h]) => {
      const x = X + dx!, hw = (w! / 2) * thin;
      let bits = '', thornsD = '';
      for (let y = 20; y < h! - 10; y += 26) { bits += `M${n(x - 5)} ${rim - y}l5-9l5 9`; thornsD += `M${n(x - hw)} ${rim - y}l-6-3M${n(x + hw)} ${rim - y}l6-3`; }
      const tops = [-1, 1].map((s) => [30, 70].map((y) => `<path d="M${n(x + s * hw)} ${rim - h! + y - 14}q${s * 14}-14 ${s * 11}-26q${-s * 14} 6 ${-s * 11} 26" fill="${thorn}"/>`).join('')).join('');
      return `${thorns(thornsD).replace(thorn, '#7A3B2E')}${tops}<path d="M${n(x - hw)} ${rim}V${rim - h! + 12}L${x} ${rim - h!}L${n(x + hw)} ${rim - h! + 12}V${rim}z" fill="${colour}"/><path d="${bits}" stroke="${dark}" stroke-width="4" fill="none"/>`;
    }).join('');
    case 'star': {
      const r = 74;
      let d = '';
      for (let i = 0; i < 5; i++) {
        const a = rad(-90 + i * 72), b = rad(-90 + i * 72 + 36);
        d += `${i ? 'L' : 'M'}${n(X + Math.cos(a) * r * thin)} ${n(rim - 58 + Math.sin(a) * r)}Q${n(X + Math.cos(b) * r * 0.62)} ${n(rim - 58 + Math.sin(b) * r * 0.62)} ${n(X + Math.cos(a + rad(72)) * r * thin)} ${n(rim - 58 + Math.sin(a + rad(72)) * r)}`;
      }
      let ribs = '', dots = '';
      for (let i = 0; i < 5; i++) {
        const a = rad(-90 + i * 72);
        ribs += `M${X} ${rim - 58}L${n(X + Math.cos(a) * r * 0.9 * thin)} ${n(rim - 58 + Math.sin(a) * r * 0.9)}`;
        for (const k of [0.32, 0.55, 0.78]) dots += `<circle cx="${n(X + Math.cos(a + 0.28) * r * k * 0.84)}" cy="${n(rim - 58 + Math.sin(a + 0.28) * r * k * 0.84)}" r="2.6" fill="${thorn}"/>`;
      }
      return `<path d="${d}z" fill="${colour}"/><path d="${ribs}" stroke="${dark}" stroke-width="4" stroke-linecap="round"/>${dots}<circle cx="${X}" cy="${rim - 58}" r="13" fill="#FFC933"/>`;
    }
    case 'cluster': return [[-44, 96, 34], [42, 104, 34], [-16, 150, 38], [22, 128, 36], [2, 82, 38]].map(([dx, h, w]) => {
      const x = X + dx!, hw = (w! / 2) * thin;
      let d = '';
      for (let y = 8; y < h! - 6; y += 13) for (const u of [-0.55, 0, 0.55]) d += `M${n(x + u * hw - 4)} ${n(rim - y - 3 - (u ? 0 : 6))}l4 4l4-4`;
      return `<rect x="${n(x - hw)}" y="${rim - h!}" width="${n(2 * hw)}" height="${h}" rx="${n(hw)}" fill="${colour}" stroke="${dark}" stroke-width="2"/>${thorns(d)}`;
    }).join('');
    case 'paddles': return [[X, rim + 4, 0, 1.15], [X - 22, rim - 92, -30, 0.92], [X + 24, rim - 88, 34, 0.86], [X + 2, rim - 110, 3, 0.98], [X - 66, rim - 164, -20, 0.6], [X + 14, rim - 200, 14, 0.62]].map(([x, y, r, s], i) => {
      const a = r! + Math.sign(r!) * droop * 34;
      let spots = '';
      for (let v = 14; v < 96; v += 16) for (const u of [-18, -6, 6, 18]) spots += `<circle cx="${u + (v % 32 ? 4 : -2)}" cy="${-v}" r="2.8"/>`;
      return `<g transform="translate(${x} ${y})rotate(${n(a)})scale(${s})"><path d="M0 0C-30-6-36-36-34-60C-32-90-14-102 0-104C14-102 32-90 34-60C36-36 30-6 0 0z" fill="${i % 2 ? dark : colour}"/><g fill="${thorn}">${spots}</g></g>`;
    }).join('');
    case 'stones': return [[-34, 30, colour], [34, 32, dark], [0, 38, colour]].map(([dx, r, c], i) => {
      const x = X + Number(dx), k = Number(r), y = rim - k * 0.55;
      return `<path d="M${x - k} ${rim + 2}C${x - k * 1.1} ${n(y - k)} ${x - k * 0.2} ${n(y - k * 0.9)} ${x} ${n(y - k * 0.42)}C${x + k * 0.2} ${n(y - k * 0.9)} ${x + k * 1.1} ${n(y - k)} ${x + k} ${rim + 2}z" fill="${c}"/><path d="M${x - k * 0.7} ${n(y - k * 0.36)}l8 6l-3 8M${x + k * 0.36} ${n(y - k * 0.42)}l7 7l6-3" stroke="${thorn}" stroke-width="3.4" stroke-linecap="round" fill="none"/>${i === 2 ? `<g transform="translate(${x} ${n(y - k * 0.55)})scale(.44)">${flower('daisy', '#FFFFFF', '#FFC933', '#FFC933')}</g>` : ''}`;
    }).join('');
  }
}

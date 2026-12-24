// The scroll page about where the subscription money goes: what is where in the drawing, and what happens when.
// Everything follows from one number, `p`: 0 at the first text, 1 at the second, and so on. No amounts anywhere, and
// every cost gets the same pipe and the same plant size, so that nothing suggests how much goes where.

/** The steps, in reading order. Each has a title and a text in the i18n files (`costs.<step>.title`). */
export const STEPS = ['intro', 'in', 'vat', 'pay', 'hosting', 'ai', 'books', 'rest', 'end'] as const;
export type Step = (typeof STEPS)[number];

/** How someone pays: through the store of the app, or on the website. */
export type Route = 'store' | 'provider';
export type Symbol = Route | 'vat' | 'hosting' | 'ai' | 'books';

export interface Cost { step: Step; species: string; pot: string; ink: string; potShape: 0 | 1 | 2 | 3; x: number; shelf: number }

const INK = '#2A1240', CREAM = '#FFF3E0';
/** Where the pots stand, in the drawing's own units (1000 wide): in the order of the pipe, left and right in turn. */
export const COSTS: readonly Cost[] = [
  { step: 'vat', species: 'Zamioculcas zamiifolia', pot: '#FF5A36', ink: INK, potShape: 2, x: 230, shelf: 720 },
  { step: 'pay', species: 'Pilea peperomioides', pot: '#FFC933', ink: INK, potShape: 2, x: 770, shelf: 915 },
  { step: 'hosting', species: 'Monstera deliciosa', pot: '#3D6BFF', ink: CREAM, potShape: 2, x: 230, shelf: 1110 },
  { step: 'ai', species: 'Goeppertia insignis', pot: '#F08BC0', ink: INK, potShape: 2, x: 770, shelf: 1305 },
  { step: 'books', species: 'Spathiphyllum wallisii', pot: '#FFFFFF', ink: INK, potShape: 2, x: 230, shelf: 1500 }
];
export const PLANT_SCALE = 0.6;
/** The pipe: down the middle, from the funnel to the owner's own plants. */
export const PIPE = { x: 500, top: 400, bottom: 1620, reach: 200 } as const;
/** The branch to a cost runs this far above its shelf. */
export const BRANCH = 285;
export const FLOOR = 1905;
export const OWN = [
  { species: 'Strelitzia reginae', pot: '#F08BC0', potShape: 1, decoration: 'dots', x: 300 },
  { species: 'Dracaena trifasciata', pot: '#FFC933', potShape: 0, decoration: 'star', x: 500 },
  { species: 'Pelargonium × hortorum', pot: '#3D6BFF', potShape: 3, decoration: 'heart', x: 700 }
] as const;

const clamp = (v: number) => Math.min(1, Math.max(0, v));
const smooth = (t: number) => t * t * (3 - 2 * t);
/** 0 before `from`, 1 after `to`, and in between on its way. */
export const ramp = (p: number, from: number, to: number): number => clamp((p - from) / (to - from));

/** The coin falls into the can, then the can tips over and pours. */
export const coin = (p: number): number => ramp(p, 0.95, 1.15) ** 2;
export const tilt = (p: number): number => smooth(ramp(p, 1.15, 1.3));
export const pour = (p: number): number => ramp(p, 1.28, 1.38);

/** How far down the middle pipe the money has come. */
export function depth(p: number): number {
  const stops = [...COSTS.map((c) => c.shelf - BRANCH), PIPE.bottom];
  // The first stretch waits for the can. Each stretch is full when the branch at its end starts to fill.
  return stops.reduce((y, stop, i) => y + (stop - (stops[i - 1] ?? PIPE.top)) * ramp(p, i ? i + 1.3 : 1.38, i + 1.5), PIPE.top);
}
/** How far the money has come in the branch of a step. */
export const branch = (step: Step, p: number): number => {
  const i = STEPS.indexOf(step);
  return ramp(p, i - 0.5, i - 0.35);
};
/** Thirsty until the money gets there. In steps, so that a plant is not redrawn for nothing. */
export const droop = (step: Step, p: number): number => {
  const i = STEPS.indexOf(step);
  return Math.round((1 - smooth(ramp(p, i - 0.35, i))) * 0.85 * 40) / 40;
};

export interface Box { x: number; y: number; w: number; h: number }
/** A cost, with the pipe that feeds it still in view. */
const near = (c: Cost): Box => ({ x: c.x < PIPE.x ? 0 : 460, y: c.shelf - BRANCH - 30, w: 540, h: BRANCH + 120 });
/** What the camera looks at in each step. */
export const VIEWS: Record<Step, Box> = {
  intro: { x: 40, y: -40, w: 920, h: 2065 },
  in: { x: 150, y: -40, w: 500, h: 480 },
  vat: near(COSTS[0]!),
  pay: near(COSTS[1]!),
  hosting: near(COSTS[2]!),
  ai: near(COSTS[3]!),
  books: near(COSTS[4]!),
  rest: { x: 180, y: 1585, w: 640, h: 430 },
  end: { x: 40, y: -40, w: 920, h: 2065 }
};

export interface Camera { x: number; y: number; scale: number }
/** The middle of what is in view, and how large it is drawn, when it has to fit in `w` by `h` pixels. */
export function camera(p: number, w: number, h: number): Camera {
  const i = Math.min(STEPS.length - 2, Math.max(0, Math.floor(p)));
  const [a, b] = [VIEWS[STEPS[i]!], VIEWS[STEPS[i + 1]!]].map((v) => ({ x: v.x + v.w / 2, y: v.y + v.h / 2, scale: Math.min(w / v.w, h / v.h) })) as [Camera, Camera];
  const t = smooth(ramp(p - i, 0.2, 0.8));
  const mix = (from: number, to: number) => from + (to - from) * t;
  return { x: mix(a.x, b.x), y: mix(a.y, b.y), scale: Math.exp(mix(Math.log(a.scale), Math.log(b.scale))) };
}

/** A text is there around its own step and gone half way to the next. */
export const shown = (i: number, p: number): number => 1 - ramp(Math.abs(p - i), 0.36, 0.49);

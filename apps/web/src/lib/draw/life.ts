// What makes a pot somebody: its face, the legs of the plant that sits in it, and what it does when it is looked after.
// A moment is worked out from the time since it started and nothing else, so every app shows the same (shared/drawings/).
import { n } from './shapes.ts';

/** What happens to a plant while people watch, by the care that was logged. */
export type Act = 'watered' | 'fertilised' | 'repotted' | 'pruned' | 'pest_treated';
/** How long each takes, in milliseconds. */
export const ACTS: Readonly<Record<Act, number>> = { watered: 4000, fertilised: 4000, repotted: 7200, pruned: 5200, pest_treated: 4600 };
/** How much larger the pot is after repotting. */
export const NEW_POT = 1.16;

/** `sad` is thirsty, `upset` does not want to be up in the air. */
export type Mood = 'smile' | 'sad' | 'upset' | 'grin';
/** A leg from the hip: degrees of the thigh, and of the shin from there. Positive is to the left. */
export type Leg = readonly [thigh: number, shin: number];

/** The legs when nothing happens: a little apart. */
export const REST: readonly [Leg, Leg] = [[13, -9], [-13, 9]];

export interface Moment {
  mood: Mood;
  /** Where the eyes look: -1 to 1. */
  lookX: number;
  lookY: number;
  legs: readonly [Leg, Leg];
  /** 1 when the legs stick out of the pot, 0 when they are pulled in. */
  out: number;
  /** How far the plant is out of its pot, and how it swings there. */
  lift: number;
  swing: number;
  /** The leaves: how they lean, and how high they stand. */
  lean: number;
  stretch: number;
  /** The old pot goes to 0, then the new one comes from 0. */
  pot: number;
  renewed: boolean;
  /** 0 is the place of the plant in the old pot, 1 in the new one. */
  settled: number;
}

const rad = (a: number) => (a * Math.PI) / 180;
/** From 0 to 1 between two times, slow at both ends. */
function between(ms: number, from: number, to: number): number {
  const t = Math.min(1, Math.max(0, (ms - from) / (to - from)));
  return t * t * (3 - 2 * t);
}
/** From 0 to 1 and back, with a while at 1. */
const during = (ms: number, from: number, to: number, edge: number) => between(ms, from, from + edge) * (1 - between(ms, to - edge, to));
/** Swings to and fro: `per` times a second. */
const wave = (ms: number, per: number) => Math.sin((ms / 1000) * per * 2 * Math.PI);
/** From 0 to 1, a little over it, and back to 1. */
function spring(ms: number, from: number, to: number): number {
  const t = Math.min(1, Math.max(0, (ms - from) / (to - from)));
  return t === 0 || t === 1 ? t : 1 - Math.cos(t * 9.5) * ((1 - t) * (1 - t));
}

/** How much of its thirst a plant still has: water makes it stand up. */
export const thirstLeft = (act: Act, ms: number): number => (act === 'watered' ? 1 - between(ms, 1200, 2500) : 1);

const HAPPY: Readonly<Record<Act, number>> = { watered: 2100, fertilised: 2100, repotted: 5300, pruned: 3500, pest_treated: 2800 };

export function momentOf(act: Act, ms: number): Moment {
  const end = ACTS[act];
  const happy = HAPPY[act];
  const joy = during(ms, happy, end, 300);
  const kick = wave(ms, 2.6) * 34 * joy;
  const legs = (thigh: number, shin: number, both = 0): [Leg, Leg] => [[REST[0][0] + both + thigh, REST[0][1] + shin], [REST[1][0] - both + thigh, REST[1][1] + shin]];
  const glad: Mood = ms >= happy && ms < end - 250 ? 'grin' : 'smile';
  const moment: Moment = {
    mood: glad, lookX: 0, lookY: 0, legs: legs(kick, -kick * 0.7, 10 * joy), out: 1,
    lift: 0, swing: 0, lean: 0, stretch: 1, pot: 1, renewed: false, settled: 0
  };
  switch (act) {
    case 'watered':
    case 'fertilised':
      // It sees the can coming.
      return { ...moment, mood: ms < 1500 ? 'sad' : glad, lean: wave(ms, 2.6) * 2.4 * joy, stretch: 1 + 0.025 * Math.abs(wave(ms, 2.6)) * joy };
    case 'pest_treated': {
      const shake = during(ms, 350, 2500, 250);
      return {
        ...moment, mood: ms < 2500 ? 'upset' : glad, lean: wave(ms, 5) * 11 * shake + wave(ms, 2.6) * 2.4 * joy, stretch: 1 - 0.05 * Math.abs(wave(ms, 5)) * shake,
        legs: legs(kick - wave(ms, 5) * 20 * shake, wave(ms, 5) * 16 * shake, 10 * joy)
      };
    }
    case 'pruned': {
      const cut = between(ms, 900, 3000);
      const fluff = spring(ms, 3300, 4200);
      return {
        ...moment, lookX: ms < 700 ? 0 : ms < 3200 ? Math.max(-1, Math.min(1, 1 - ((ms - 800) / 2100) * 2)) : 0, lookY: -1 * during(ms, 500, 3500, 200),
        lean: wave(ms, 2.6) * 4.5 * joy, stretch: 1 - 0.1 * cut + 0.1 * fluff, legs: legs(kick + wave(ms, 0.9) * 9 * (1 - joy), -kick * 0.7, 10 * joy)
      };
    }
    case 'repotted': {
      const up = between(ms, 500, 1300), down = between(ms, 3500, 4100);
      const air = during(ms, 700, 4000, 350);
      const kicking = wave(ms, 3.4) * 46 * air;
      // Afterwards it looks around: left, right, and then it likes it.
      const lookX = -during(ms, 4450, 4900, 130) + during(ms, 4870, 5320, 130);
      const landing = during(ms, 4050, 4400, 140);
      return {
        ...moment, mood: ms > 350 && ms < 4250 ? 'upset' : glad, lookX,
        // In the air every leg goes its own way.
        legs: air > 0
          ? [[12 + kicking, -14 - wave(ms + 90, 3.4) * 40 * air], [-12 + wave(ms + 40, 3.4) * 46 * air, 14 - wave(ms + 130, 3.4) * 40 * air]]
          : legs(kick, -kick * 0.7, 10 * joy),
        out: ms < 2500 ? 1 - between(ms, 250, 500) : spring(ms, 4150, 4600),
        lift: up * (1 - down), swing: wave(ms, 0.9) * 7 * air, lean: wave(ms, 1.8) * 3 * air + wave(ms, 2.6) * 2.4 * joy, stretch: 1 - 0.07 * landing,
        pot: ms < 2350 ? 1 - between(ms, 1650, 2000) : spring(ms, 2350, 3000), renewed: ms >= 2350, settled: down
      };
    }
  }
}

const line = (d: string, colour: string, width: number) => `<path d="${d}" stroke="${colour}" stroke-width="${width}" stroke-linecap="round" fill="none"/>`;

/** A face around its middle, on a pot of 112 wide. */
export function face(mood: Mood, ink: string, lookX = 0, lookY = 0): string {
  const eye = (x: number, r: number) => `<circle cx="${n(x + lookX * 8)}" cy="${n(-4 + lookY * 6)}" r="${r}" fill="${ink}"/>`;
  switch (mood) {
    case 'smile': return `${eye(-17, 4.6)}${eye(17, 4.6)}${line(`M${n(-10 + lookX * 5)} 8q10 11 20 0`, ink, 4.5)}`;
    case 'sad': return line('M-22 -4q5 5 10 0M12 -4q5 5 10 0', ink, 4) + line('M-9 17q9 -9 18 0', ink, 4.5);
    case 'upset': return `${eye(-17, 4.6)}${eye(17, 4.6)}${line('M-25 -12L-13 -17M25 -12L13 -17', ink, 3.6)}${line('M-12 20q12 -15 24 0', ink, 4.8)}`;
    case 'grin': return `${line('M-23 -3q6 -9 12 0M11 -3q6 -9 12 0', ink, 4.4)}<path d="M-13 6H13Q12 21 0 21Q-12 21 -13 6z" fill="${ink}" stroke="${ink}" stroke-width="3" stroke-linejoin="round"/><path d="M-6 17Q0 11 6 17Q0 21 -6 17z" fill="#FF8A8A"/>`;
  }
}

const SKIN = '#3FB673', FOOT = '#2B9A5E';
/** One leg from the hip at (0, 0), 38 long. `side` is -1 for the left one. */
const leg = (side: number, [thigh, shin]: Leg) =>
  `<g class="thigh" transform="rotate(${n(thigh)})">${line('M0 0V14', SKIN, 8)}<g class="shin" transform="translate(0 14)rotate(${n(shin)})">${line('M0 0V14', SKIN, 8)}<ellipse cx="${side * 4}" cy="17" rx="9" ry="6" fill="${FOOT}"/></g></g>`;

/** Both legs, `apart` from the middle of the pot. */
export function legs(x: number, y: number, apart: number, size: number, pose: readonly [Leg, Leg], out = 1): string {
  const one = (side: number, angles: Leg) => `<g transform="translate(${n(x + side * apart)} ${n(y)})scale(${s3(size * Math.min(1, 0.4 + out))} ${s3(size * out)})">${leg(side, angles)}</g>`;
  return out > 0 ? `<g class="legs">${one(-1, pose[0])}${one(1, pose[1])}</g>` : '';
}
const s3 = (v: number) => Math.round(v * 1000) / 1000;

/** The roots with the soil around them, from the middle of its top. It is as deep as 54. */
export const ROOTS = `<path d="M-41 -6H41C43 24 26 54 0 55C-26 54 -43 24 -41 -6z" fill="#7A4A30"/>${line('M-31 8q4 14 -2 24M30 4q-6 12 2 26M-14 40q8 2 10 12M17 38q-8 4 -6 12', '#A06A48', 3.4)}`;

/** Where things are on the drawing, for what happens around it. */
export interface Place {
  /** The top of the pot, and the middle of its face. */
  top: number;
  face: number;
  /** Size of the pot; 1 is 112 wide. */
  size: number;
  /** Leaves to sit on, and places to cut from left to right. */
  leaves: readonly { x: number; y: number }[];
  ends: readonly { x: number; y: number }[];
}

const X = 150;
const at = (x: number, y: number, turn: number, size: number, inner: string) => `<g transform="translate(${n(x)} ${n(y)})rotate(${n(turn)})scale(${s3(size)})">${inner}</g>`;

/** Little stars that fly from the face. */
function stars(ms: number, from: number, to: number, { face: y, size }: Place): string {
  let out = '';
  for (let k = 0; from + k * 80 < to - 700; k++) {
    const t = (ms - from - k * 80) / 950;
    if (t <= 0 || t >= 1) continue;
    const a = rad(((k * 137) % 230) - 205);
    const far = 34 * size + 92 * (1 - (1 - t) * (1 - t));
    out += at(X + Math.cos(a) * far, y + Math.sin(a) * far + 26 * t * t, k * 40 + t * 120, Math.sin(Math.PI * t) * (k % 3 ? 0.75 : 1.1),
      '<path d="M0 -17L4.7 -5.6L17 -5L7.4 2.8L10.6 15L0 8.2L-10.6 15L-7.4 2.8L-17 -5L-4.7 -5.6z" fill="#FFC933" stroke="#F5A300" stroke-width="3" stroke-linejoin="round"/>');
  }
  return out;
}

// The end of the spout is at (0, 0), so that the water starts there.
const CAN = `<g transform="translate(104 4)"><path d="M26 -20C62 -34 64 30 26 26" fill="none" stroke="#C93A1B" stroke-width="9" stroke-linecap="round"/><path d="M-28 22L-84 -14" stroke="#C93A1B" stroke-width="12"/><path d="M-100 -9L-84 -29L-76 -23L-92 -2z" fill="#FF5A36" stroke="#FF5A36" stroke-width="4" stroke-linejoin="round"/><path d="M-32 -26H32L28 36Q27 42 21 42H-21Q-27 42 -28 36z" fill="#FF5A36"/><ellipse cx="0" cy="-26" rx="32" ry="7" fill="#7E1F0C"/></g>`;
const BOTTLE = `<g transform="translate(50 0)"><path d="M-30 -13H-44Q-49 -13 -49 -8V8Q-49 13 -44 13H-30z" fill="#17603B"/><path d="M-32 -12Q-18 -13 -12 -27Q-10 -31 -5 -31H46Q54 -31 54 -23V23Q54 31 46 31H-5Q-10 31 -12 27Q-18 13 -32 12z" fill="#F5A300"/><rect x="2" y="-31" width="36" height="62" fill="#FFF3E0"/><path d="M20 18C6 10 6 -8 20 -18C34 -8 34 10 20 18z" fill="#1F8451"/><path d="M20 16V-8" stroke="#F5A300" stroke-width="3" stroke-linecap="round"/></g>`;

/** Something is poured into the pot from the right. */
function pour(ms: number, food: boolean, { top }: Place): string {
  const here = between(ms, 0, 600) * (1 - between(ms, 2900, 3500));
  const tilt = between(ms, 500, 950) * (1 - between(ms, 2500, 2850));
  const x = (food ? 212 : 205) + (1 - here) * 120, y = top - 74 - (1 - here) * 70;
  let out = '';
  const [from, to] = [900, 2600];
  // Drops one after the other, so close that water is a stream. Food falls in grains.
  for (let k = 0; from + k * (food ? 55 : 28) < to; k++) {
    const t = (ms - from - k * (food ? 55 : 28)) / 420;
    if (t <= 0 || t >= 1) continue;
    const px = x - 2 - 40 * t + (food ? ((k * 7) % 11) - 5 : 0), py = y + 4 + (top - y - 2) * (0.25 * t + 0.75 * t * t);
    out += food
      ? `<circle cx="${n(px)}" cy="${n(py)}" r="${k % 2 ? 5.4 : 4.2}" fill="${k % 3 ? '#FFC933' : '#FF7A29'}"/>`
      : `<circle cx="${n(px)}" cy="${n(py)}" r="${n(6 - 1.6 * t)}" fill="#4FA8F0"/>`;
  }
  if (!food) for (let k = 0; k < 9; k++) {
    const t = (ms - from - 420 - k * 170) / 380;
    if (t <= 0 || t >= 1) continue;
    out += `<circle cx="${n(x - 42 + (k % 2 ? 1 : -1) * (6 + 22 * t))}" cy="${n(top - 2 - 60 * t * (1 - t) + 10 * t * t)}" r="${n(3.6 * (1 - t * 0.6))}" fill="#8CCBFA"/>`;
  }
  return out + (here > 0 ? at(x, y, food ? tilt * -48 : 12 - tilt * 44, Math.min(1, 0.3 + here), food ? BOTTLE : CAN) : '');
}

/** Small spots on the leaves that are shaken off and fall away. */
function bugs(ms: number, { top, leaves }: Place, lean: number): string {
  let out = '';
  for (let k = 0; k < 18 && leaves.length; k++) {
    const leaf = leaves[(k * 7) % leaves.length]!;
    const x = leaf.x + ((k * 13) % 17) - 8, y = leaf.y + ((k * 5) % 13) - 6;
    const t = (ms - 650 - k * 85) / 1000;
    const a = rad(lean);
    const on = { x: X + (x - X) * Math.cos(a) - (y - top) * Math.sin(a), y: top + (x - X) * Math.sin(a) + (y - top) * Math.cos(a) };
    const side = k % 2 ? 1 : -1;
    const p = t <= 0 ? on : { x: x + side * (70 + ((k * 31) % 60)) * t, y: y - 150 * t + 420 * t * t };
    if (p.y > 456) continue;
    out += at(p.x, p.y, t <= 0 ? k * 50 : k * 50 + side * 500 * t, between(ms, 0, 300),
      `<path d="M-6 -4L6 4M-6 4L6 -4M0 -6V6" stroke="#5A3420" stroke-width="1.8" stroke-linecap="round"/><ellipse cx="0" cy="0" rx="4.6" ry="3.8" fill="#8A4B12"/>`);
  }
  return out;
}

/** Shoots that stick out are cut off one by one, from right to left. */
function haircut(ms: number, { ends }: Place): string {
  let out = '';
  const shoots = ends.toReversed();
  const step = 520;
  shoots.forEach((end, k) => {
    const cut = 1000 + k * step;
    const t = Math.max(0, (ms - cut) / 1000);
    const out_ = (end.x - X) * 0.35;
    const y = end.y + 24 * t * -1 + 430 * t * t;
    if (y > 456) return;
    const turn = out_ + (k % 2 ? -1 : 1) * 260 * t;
    out += at(end.x + (k % 2 ? -34 : 34) * t, y, turn, between(ms, 0, 450) * 1.15,
      `<path d="M0 6C-3 -8 3 -18 0 -32" stroke="#78AB35" stroke-width="4" stroke-linecap="round" fill="none"/><path d="M0 -26C-15 -32 -15 -48 0 -58C15 -48 15 -32 0 -26z" fill="#A9D45C"/><path d="M0 -12C8 -22 20 -22 26 -18C20 -8 10 -6 0 -12z" fill="#8FC043"/>`);
    // Snippets fly from the scissors.
    for (let j = 0; j < 3; j++) {
      const s = (ms - cut) / 700;
      if (s > 0 && s < 1) out += at(end.x + (j - 1) * 46 * s, end.y - 50 * s + 190 * s * s, j * 70 + 300 * s, 1 - s * 0.4, '<path d="M-6 0Q0 -6 6 0Q0 6 -6 0z" fill="#8FC043"/>');
    }
  });
  // The scissors go from one shoot to the next, and close there.
  const here = between(ms, 350, 850) * (1 - between(ms, 3000, 3500));
  if (here <= 0 || !shoots.length) return out;
  const path = Math.max(0, Math.min(shoots.length - 1, (ms - 1000) / step));
  const i = Math.min(shoots.length - 2, Math.floor(path));
  const [a, b] = [shoots[Math.max(0, i)]!, shoots[Math.max(0, i) + 1] ?? shoots[0]!];
  const k = between(path - Math.max(0, i), 0.25, 1);
  const beat = ms < 1000 ? 1 : ms > 1000 + (shoots.length - 1) * step + 200 ? 0.4 : Math.abs(Math.cos((path % 1) * Math.PI)) < 0.5 ? 1 : 1 - Math.abs(Math.cos((path % 1) * Math.PI));
  const open = 6 + 24 * beat;
  const blade = (s: number) => `<g transform="rotate(${n(s * open)})"><path d="M0 0L-52 ${-4 * s}Q-30 ${7 * s} 0 ${7 * s}z" fill="#C9D3E0"/><path d="M0 0L-52 ${-4 * s}L0 ${-3 * s}z" fill="#8FA0B8"/><path d="M0 0L22 ${-9 * s}" stroke="#F0442E" stroke-width="8" stroke-linecap="round"/><ellipse cx="38" cy="${-15 * s}" rx="16" ry="11" fill="none" stroke="#F0442E" stroke-width="8"/></g>`;
  return out + at(a.x + (b.x - a.x) * k + 34 + (1 - here) * 130, a.y + (b.y - a.y) * k - 4 - (1 - here) * 60, 8, 0.95, `${blade(1)}${blade(-1)}<circle cx="0" cy="0" r="4" fill="#5A6A80"/>`);
}

/** On a photo nobody knows where the leaves and the pot are: this is where they usually are. */
const ON_PHOTO: Place = {
  top: 270, face: 330, size: 1, ends: [{ x: 78, y: 110 }, { x: 126, y: 62 }, { x: 176, y: 58 }, { x: 224, y: 104 }],
  leaves: Array.from({ length: 16 }, (_, k) => ({ x: 150 + Math.cos(k * 2.4) * 22 * Math.sqrt(k), y: 160 + Math.sin(k * 2.4) * 24 * Math.sqrt(k) }))
};
/** The same for a plant that is shown as a photo: what happens in front of it, and how the photo itself moves (in units of the drawing). */
export function onPhoto(act: Act, ms: number): { scene: string; up: number; turn: number; stretch: number } {
  const { lift, swing, lean, stretch } = momentOf(act, ms);
  return { scene: around(act, ms, ON_PHOTO), up: lift * 44, turn: swing + lean * 0.6, stretch };
}

/** What happens in front of the plant. */
export function around(act: Act, ms: number, place: Place): string {
  const end = ACTS[act];
  const joy = ms > HAPPY[act] ? stars(ms, HAPPY[act], end, place) : '';
  switch (act) {
    case 'watered': return pour(ms, false, place) + joy;
    case 'fertilised': return pour(ms, true, place) + joy;
    case 'pest_treated': return bugs(ms, place, momentOf(act, ms).lean) + joy;
    case 'pruned': return haircut(ms, place) + joy;
    case 'repotted': return joy;
  }
}

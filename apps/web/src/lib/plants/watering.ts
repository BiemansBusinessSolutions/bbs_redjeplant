// How often and how much to water a plant of your own (rules: shared/user-db/README.md, Watering; the same results in
// every app: shared/conformance/watering). All of it is an estimate that only suggests: the soil and the user decide.
import type { CareProfile } from '../plantdb/query.ts';
import type { CareEventRow, PlantLook } from '../userdb/repo.ts';
import { addDays } from '../userdb/time.ts';

/** Soil that is still wet is asked about again after this many days. */
export const WET_DAYS = 2;

/** For the species, by how much water it needs. */
export const BASE_DAYS: Record<CareProfile['water_need'], number> = { low: 14, medium: 7, high: 4 };
/** Percentages: how much longer (or shorter) the soil stays wet than in a light spot. */
const LIGHT = { full_sun: 75, bright_indirect: 100, partial_shade: 125, shade: 150 };
const SIZE = { large: 80, small: 120 };
/** From dark to light. */
const LIGHT_ORDER = ['shade', 'partial_shade', 'bright_indirect', 'full_sun'];

type Where = Pick<PlantLook, 'light' | 'heightCm' | 'potDiameterCm'>;

export interface Rhythm {
  /** The interval we suggest for this plant, in days. */
  days: number;
  /** The interval of its species. */
  base: number;
  /** The plant is large or small for its pot; null is neither, or not filled in. */
  size: 'large' | 'small' | null;
}

export function suggestRhythm(profile: Pick<CareProfile, 'water_need'>, { light, heightCm, potDiameterCm }: Where): Rhythm {
  const base = BASE_DAYS[profile.water_need];
  const size =
    heightCm === null || potDiameterCm === null ? null
    : heightCm > 3 * potDiameterCm ? 'large'
    : 2 * heightCm < 3 * potDiameterCm ? 'small'
    : null;
  const days = Math.floor((base * (light ? LIGHT[light] : 100) * (size ? SIZE[size] : 100) + 5000) / 10_000);
  return { days, base, size };
}

/** Whether the plant stands at least two steps darker than its species likes. */
export function tooDark(profile: Pick<CareProfile, 'light'>, light: PlantLook['light']): boolean {
  return light !== null && LIGHT_ORDER.indexOf(profile.light) - LIGHT_ORDER.indexOf(light) >= 2;
}

/** A guess at the millilitres for one watering, or null when a guess makes no sense. */
export function waterAmount(
  species: { scientificName: string; family: string | null; care: Pick<CareProfile, 'category' | 'soil_moisture'> | undefined } | undefined,
  potDiameterCm: number | null
): number | null {
  if (!species?.care || potDiameterCm === null || potDiameterCm > 21 || species.care.category === 'outdoor') return null;
  // Orchids stand in bark and air plants in nothing at all.
  if (species.family === 'Orchidaceae' || species.scientificName.startsWith('Tillandsia')) return null;
  // The soil in a pot of the usual shape, 90% full; a share of it in water.
  const soil = 0.527 * 0.9 * potDiameterCm ** 3;
  const ml = soil * (species.care.soil_moisture === 'dry_between' ? 0.2 : 0.15);
  const step = ml < 100 ? 25 : 50;
  return Math.max(25, Math.round(ml / step) * step);
}

/** The latest "still wet" counts as long as the plant got no water after it. */
export const wetSince = (lastWateredAt: string | null, lastWetAt: string | null): boolean =>
  lastWetAt !== null && (lastWateredAt === null || Date.parse(lastWetAt) > Date.parse(lastWateredAt));

/** The local date the plant wants water, or null when nothing was logged. */
export function waterDue(lastWateredAt: string | null, lastWetAt: string | null, intervalDays: number): string | null {
  const next = lastWateredAt && addDays(lastWateredAt.slice(0, 10), intervalDays);
  const again = wetSince(lastWateredAt, lastWetAt) ? addDays(lastWetAt!.slice(0, 10), WET_DAYS) : null;
  return next && again ? (next > again ? next : again) : (next ?? again);
}

export interface RhythmOffer {
  kind: 'longer' | 'shorter';
  days: number;
}

const dayNumber = (occurredAt: string): number => Date.parse(`${occurredAt.slice(0, 10)}T00:00:00Z`) / 86_400_000;

/**
 * Another rhythm to offer: a longer one after "still wet" twice in a row when water was due, a shorter one after watering
 * clearly early twice in a row. `since` is when the user last chose or kept a rhythm.
 */
export function rhythmOffer(events: readonly Pick<CareEventRow, 'type' | 'occurredAt'>[], intervalDays: number, since: string | null): RhythmOffer | null {
  const log = events
    .filter((e) => (e.type === 'watered' || e.type === 'soil_wet') && (since === null || Date.parse(e.occurredAt) > Date.parse(since)))
    .sort((a, b) => Date.parse(a.occurredAt) - Date.parse(b.occurredAt));

  // Per watering: the days until the next one, and after how many days the soil was still wet.
  const cycles: { length: number; wet: number[] }[] = [];
  let start: number | null = null;
  let wet: number[] = [];
  for (const e of log) {
    const day = dayNumber(e.occurredAt);
    if (e.type === 'watered') {
      if (day === start) continue;
      if (start !== null) cycles.push({ length: day - start, wet });
      start = day;
      wet = [];
    } else if (start !== null && day - start >= intervalDays && !wet.includes(day - start)) {
      wet.push(day - start);
    }
  }

  const stillWet = [...wet];
  for (const c of cycles.toReversed()) {
    if (c.wet.length === 0) break;
    stillWet.push(...c.wet);
  }
  if (stillWet.length >= 2) {
    const longer = Math.max(Math.floor((intervalDays * 12 + 5) / 10), intervalDays + 1, ...stillWet);
    return { kind: 'longer', days: Math.min(longer, intervalDays * 2) };
  }

  // From every other day it does not get shorter.
  const early = cycles.slice(-2);
  if (intervalDays > 2 && early.length === 2 && wet.length === 0 && early.every((c) => c.wet.length === 0 && c.length * 5 <= intervalDays * 4)) {
    return { kind: 'shorter', days: Math.max(2, Math.floor((early[0]!.length + early[1]!.length + 1) / 2)) };
  }
  return null;
}

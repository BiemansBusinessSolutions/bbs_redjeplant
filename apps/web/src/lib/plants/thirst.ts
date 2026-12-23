// When a plant wants water again, and how that shows in its drawing. The rhythm is the owner's water reminder, or the
// rhythm they chose, or else what we suggest for this plant. It is an estimate: the soil decides.
import type { CareProfile } from '../plantdb/query.ts';
import type { PlantRow, ReminderRow } from '../userdb/repo.ts';
import { daysAgo } from './format.ts';
import { suggestRhythm, waterDue, wetSince } from './watering.ts';

export interface Thirst {
  /** Days until it wants water: 0 is today, negative is late, null is unknown. */
  days: number | null;
  /** The soil was still wet; in `days` the user feels it again. */
  wet: boolean;
  /** For the drawing: 0 is upright, 1 hangs over the edge of the pot. */
  droop: number;
}

type Watered = Pick<PlantRow, 'lastWateredAt' | 'lastWetAt' | 'waterIntervalDays' | 'look'>;

/** The days between waterings that count for this plant, or null when there is nothing to go by. */
export function waterInterval(plant: Pick<Watered, 'waterIntervalDays' | 'look'>, profile: CareProfile | undefined, reminder: Pick<ReminderRow, 'intervalDays'> | undefined): number | null {
  return reminder?.intervalDays ?? plant.waterIntervalDays ?? (profile ? suggestRhythm(profile, plant.look).days : null);
}

export function thirst(
  plant: Watered,
  profile: CareProfile | undefined,
  reminder: Pick<ReminderRow, 'nextDueAt' | 'intervalDays'> | undefined,
  today: string
): Thirst {
  const interval = waterInterval(plant, profile, reminder);
  const due = reminder ? reminder.nextDueAt : interval ? waterDue(plant.lastWateredAt, plant.lastWetAt, interval) : null;
  if (due === null) return { days: null, wet: false, droop: 0 };
  const days = 0 - daysAgo(due, today);
  if (days > 0) return { days, wet: wetSince(plant.lastWateredAt, plant.lastWetAt), droop: 0 };
  // Due today: it starts to hang. One interval late: as far as it goes.
  return { days, wet: false, droop: Math.min(0.85, 0.4 + (0.45 * -days) / (interval ?? 7)) };
}

/** The i18n key and values for "in 3 days", "tomorrow", "today" or "is thirsty"; undefined when unknown. */
export function thirstText({ days, wet }: Thirst): { key: string; params?: { days: number } } | undefined {
  if (days === null) return undefined;
  if (days > 1) return { key: wet ? 'thirst.feel_in_days' : 'thirst.in_days', params: { days } };
  if (days === 1) return { key: wet ? 'thirst.feel_tomorrow' : 'thirst.tomorrow' };
  return { key: days === 0 ? 'thirst.today' : 'thirst.late' };
}

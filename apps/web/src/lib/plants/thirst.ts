// When a plant wants water again, and how that shows in its drawing. The rhythm is the owner's water reminder, or
// else the interval we suggest for the species. It is an estimate: the soil decides.
import type { CareProfile } from '../plantdb/query.ts';
import { suggestInterval } from '../pwa/reminders.ts';
import type { ReminderRow } from '../userdb/repo.ts';
import { daysAgo } from './format.ts';

export interface Thirst {
  /** Days until it wants water: 0 is today, negative is late, null is unknown. */
  days: number | null;
  /** For the drawing: 0 is upright, 1 hangs over the edge of the pot. */
  droop: number;
}

export function thirst(
  lastWateredAt: string | null,
  profile: CareProfile | undefined,
  reminder: Pick<ReminderRow, 'nextDueAt' | 'intervalDays'> | undefined,
  today: string
): Thirst {
  const interval = reminder?.intervalDays ?? suggestInterval('water', profile);
  let days: number | null = null;
  if (reminder) days = -daysAgo(reminder.nextDueAt, today);
  else if (lastWateredAt && interval) days = interval - daysAgo(lastWateredAt, today);
  if (days === null || days > 0) return { days, droop: 0 };
  // Due today: it starts to hang. One interval late: as far as it goes.
  return { days, droop: Math.min(0.85, 0.4 + (0.45 * -days) / (interval ?? 7)) };
}

/** The i18n key and values for "in 3 days", "tomorrow", "today" or "is thirsty"; undefined when unknown. */
export function thirstText({ days }: Thirst): { key: string; params?: { days: number } } | undefined {
  if (days === null) return undefined;
  if (days > 1) return { key: 'thirst.in_days', params: { days } };
  return { key: days === 1 ? 'thirst.tomorrow' : days === 0 ? 'thirst.today' : 'thirst.late' };
}

// Pure reminder helpers: what is due, and the suggested interval (shared/user-db/README.md, Reminders).
import type { CareProfile } from '../plantdb/query.ts';
import { BASE_DAYS } from '../plants/watering.ts';
import type { ReminderKind, ReminderRow } from '../userdb/repo.ts';

export const REMINDER_KINDS: readonly ReminderKind[] = ['water', 'fertilise', 'repot'];

/** The suggested interval in days for this species, or null when the profile gives none. */
export function suggestInterval(kind: ReminderKind, profile: CareProfile | undefined): number | null {
  if (!profile) return null;
  if (kind === 'water') return BASE_DAYS[profile.water_need];
  if (kind === 'fertilise') return profile.fertilize_weeks === null ? null : profile.fertilize_weeks * 7;
  return profile.repot_interval_months * 30;
}

/** Reminders due on or before `today` (local `YYYY-MM-DD`). */
export function dueReminders<R extends Pick<ReminderRow, 'nextDueAt'>>(reminders: readonly R[], today: string): R[] {
  return reminders.filter((r) => r.nextDueAt <= today);
}

/** Ids from `due` that have not been notified yet on `today`, given what was stored. */
export function toNotify(due: readonly Pick<ReminderRow, 'id'>[], today: string, stored: { date: string; ids: string[] } | null): string[] {
  const seen = new Set(stored?.date === today ? stored.ids : []);
  return due.map((r) => r.id).filter((id) => !seen.has(id));
}

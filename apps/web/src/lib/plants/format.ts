// Display helpers for My plants. Days are counted on the local date as written, like the care engine.

const MS_PER_DAY = 86_400_000;
const pad = (n: number, width = 2) => String(n).padStart(width, '0');

function epochDay(date: string): number {
  const [y, m, d] = date.slice(0, 10).split('-').map(Number);
  return Date.UTC(y ?? 0, (m ?? 1) - 1, d ?? 1) / MS_PER_DAY;
}

/** Calendar days between the local date of `occurredAt` (as written) and `today` (`YYYY-MM-DD`). */
export function daysAgo(occurredAt: string, today: string): number {
  return epochDay(today) - epochDay(occurredAt);
}

/** The device's local date, `YYYY-MM-DD`. */
export function localToday(date: Date = new Date()): string {
  return `${pad(date.getFullYear(), 4)}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

/**
 * The wall-clock moment of `occurredAt` as written, as a Date whose UTC fields hold it.
 * Format it with `timeZone: 'UTC'` to show the time the user experienced, whatever the device's zone.
 */
export function asWritten(occurredAt: string): Date {
  return new Date(`${occurredAt.slice(0, 19)}Z`);
}

/**
 * The photographer's name from an iNaturalist attribution ("(c) Name, some rights reserved (CC BY)"),
 * or undefined when it names nobody (CC0 photos read "no rights reserved"). Anything else is returned as is.
 */
export function photoAuthor(attribution: string): string | undefined {
  const text = attribution.trim();
  const named = /^(?:\(c\)|©)\s*(.+?),\s*(?:some|all|no) rights reserved\b/i.exec(text);
  if (named) return named[1]!.trim();
  if (/^no rights reserved\b/i.test(text)) return undefined;
  return text || undefined;
}

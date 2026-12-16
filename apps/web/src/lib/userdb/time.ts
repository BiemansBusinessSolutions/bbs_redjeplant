// Record timestamps are UTC with milliseconds; moments the user experienced keep their local offset
// (shared/user-db/README.md). Never convert the latter to UTC.

const pad = (n: number, width = 2) => String(n).padStart(width, '0');

/** `2026-12-15T10:33:00.000Z` */
export function nowUtc(date: Date = new Date()): string {
  return date.toISOString();
}

/** Formats `date` as local time at `offsetMinutes` east of UTC, e.g. `2026-01-30T00:30:00+01:00`. */
export function formatLocal(date: Date, offsetMinutes: number): string {
  const d = new Date(date.getTime() + offsetMinutes * 60_000);
  const sign = offsetMinutes < 0 ? '-' : '+';
  const abs = Math.abs(offsetMinutes);
  return (
    `${pad(d.getUTCFullYear(), 4)}-${pad(d.getUTCMonth() + 1)}-${pad(d.getUTCDate())}` +
    `T${pad(d.getUTCHours())}:${pad(d.getUTCMinutes())}:${pad(d.getUTCSeconds())}` +
    `${sign}${pad(Math.floor(abs / 60))}:${pad(abs % 60)}`
  );
}

/** The device's local time with the offset of that moment. */
export function localTimestamp(date: Date = new Date()): string {
  return formatLocal(date, -date.getTimezoneOffset());
}

/** The device's local calendar date, `YYYY-MM-DD`. */
export function localDate(date: Date = new Date()): string {
  return `${pad(date.getFullYear(), 4)}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

/** `YYYY-MM-DD` plus `days` calendar days. */
export function addDays(date: string, days: number): string {
  const [y, m, d] = date.split('-').map(Number);
  return new Date(Date.UTC(y ?? 0, (m ?? 1) - 1, (d ?? 1) + days)).toISOString().slice(0, 10);
}

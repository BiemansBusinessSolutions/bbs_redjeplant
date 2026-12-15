import type { CareEventType, Facts, FactsInput, Season } from './types.ts';

const MS_PER_DAY = 86_400_000;

/** Days since the Unix epoch for a YYYY-MM-DD date, without any time zone conversion. */
function epochDay(date: string): number {
  const [y, m, d] = date.slice(0, 10).split('-').map(Number);
  return Date.UTC(y ?? 0, (m ?? 1) - 1, d ?? 1) / MS_PER_DAY;
}

function seasonOf(today: string): Season {
  const month = Number(today.slice(5, 7));
  if (month === 12 || month <= 2) return 'winter';
  if (month <= 5) return 'spring';
  if (month <= 8) return 'summer';
  return 'autumn';
}

/**
 * Calendar days from the latest event of `type` (by its local date, as written in `occurred_at`)
 * that is not after `today`, or null if there is none. See shared/care-rules/README.md.
 */
function daysSince(input: FactsInput, type: CareEventType): number | null {
  const today = epochDay(input.today);
  let latest: number | null = null;
  for (const event of input.events) {
    if (event.type !== type) continue;
    const day = epochDay(event.occurred_at);
    if (day > today) continue;
    if (latest === null || day > latest) latest = day;
  }
  return latest === null ? null : today - latest;
}

export function computeFacts(input: FactsInput): Facts {
  return {
    days_since_watered: daysSince(input, 'watered'),
    days_since_fertilised: daysSince(input, 'fertilised'),
    days_since_repotted: daysSince(input, 'repotted'),
    season: seasonOf(input.today),
    water_need: input.profile.water_need,
    soil_moisture_pref: input.profile.soil_moisture,
    light_pref: input.profile.light,
    repot_interval_months: input.profile.repot_interval_months,
    symptoms: [...new Set(input.symptoms)].sort(),
  };
}

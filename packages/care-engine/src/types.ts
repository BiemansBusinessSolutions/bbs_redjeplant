/** Shared care-engine contract types. Keys are snake_case to match shared/care-rules JSON. */

export type CareEventType = 'watered' | 'fertilised' | 'repotted' | 'moved' | 'pruned' | 'pest_treated' | 'note';

export type Season = 'winter' | 'spring' | 'summer' | 'autumn';

export interface CareProfileInput {
  water_need: 'low' | 'medium' | 'high';
  soil_moisture: 'dry_between' | 'slightly_moist' | 'moist';
  light: 'full_sun' | 'bright_indirect' | 'partial_shade' | 'shade';
  repot_interval_months: number;
}

export interface CareEventInput {
  type: CareEventType;
  /** RFC 3339 timestamp with offset, e.g. 2026-01-30T20:00:00+01:00. */
  occurred_at: string;
}

export interface FactsInput {
  profile: CareProfileInput;
  events: CareEventInput[];
  symptoms: string[];
  /** Local calendar date, YYYY-MM-DD. */
  today: string;
}

export interface Facts {
  days_since_watered: number | null;
  days_since_fertilised: number | null;
  days_since_repotted: number | null;
  season: Season;
  water_need: CareProfileInput['water_need'];
  soil_moisture_pref: CareProfileInput['soil_moisture'];
  light_pref: CareProfileInput['light'];
  repot_interval_months: number;
  symptoms: string[];
}

/** Shared care-engine contract types. Keys are snake_case to match shared/care-rules JSON. */

export type CareEventType = 'watered' | 'soil_wet' | 'fertilised' | 'repotted' | 'moved' | 'pruned' | 'pest_treated' | 'note';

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

/** A care rule as stored in shared/care-rules/rules/*.json. */
export interface Rule {
  id: string;
  /** JsonLogic condition over Facts. */
  when: Record<string, unknown>;
  /** i18n key, e.g. cause.thirsty. */
  cause: string;
  /** i18n keys, e.g. action.water_thoroughly. */
  actions: string[];
  /** 1–100; higher is more important. */
  weight: number;
}

/** One matched rule, in ranked order. */
export interface Advice {
  rule_id: string;
  cause: string;
  actions: string[];
  weight: number;
}

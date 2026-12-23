// Care advice for one plant: the shared care engine's ranked rules, plus template tips from the profile.
// Output is i18n keys; the page renders them. Symptoms arrive with observations (Phase 6).
import { computeFacts, evaluateRules, type Advice, type CareEventType, type Rule, type Season } from '@rjp/care-engine';
import type { CareProfile } from '../plantdb/query.ts';
import { RULES } from './rules.ts';

export type Tip = { key: string; params?: Record<string, string | number> };

export interface CareAdvice {
  /** Matched rules, most important first. Empty means nothing urgent. */
  urgent: Advice[];
  tips: Tip[];
  /** Days since the last event of each kind, or null. */
  last: { watered: number | null; fertilised: number | null; repotted: number | null };
  season: Season;
}

export interface CareEventLike {
  type: CareEventType;
  occurredAt: string;
}

const GROWING: ReadonlySet<Season> = new Set(['spring', 'summer']);

export function buildAdvice(
  profile: CareProfile,
  events: readonly CareEventLike[],
  today: string,
  rules: readonly Rule[] = RULES,
  /** The plant's own rhythm says it does not want water yet, which beats a rule for all plants. */
  notThirsty = false
): CareAdvice {
  const facts = computeFacts({
    profile: {
      water_need: profile.water_need,
      soil_moisture: profile.soil_moisture,
      light: profile.light,
      repot_interval_months: profile.repot_interval_months
    },
    events: events.map((e) => ({ type: e.type, occurred_at: e.occurredAt })),
    symptoms: [],
    today
  });

  const tips: Tip[] = [{ key: `advice.water.${profile.soil_moisture}` }];
  if (facts.season === 'winter') tips.push({ key: 'advice.water.winter' });
  tips.push({ key: `advice.light.${profile.light}` });
  if (profile.fertilize_weeks !== null) {
    tips.push(
      GROWING.has(facts.season)
        ? { key: 'advice.feed.every_weeks', params: { weeks: profile.fertilize_weeks } }
        : { key: 'advice.feed.rest' }
    );
  }
  const months = profile.repot_interval_months;
  tips.push(
    months % 12 === 0
      ? { key: months === 12 ? 'advice.repot.every_year' : 'advice.repot.every_years', params: { years: months / 12 } }
      : { key: 'advice.repot.every_months', params: { months } }
  );

  return {
    urgent: evaluateRules(facts, rules).filter((a) => !(notThirsty && a.cause === 'cause.thirsty')),
    tips,
    last: {
      watered: facts.days_since_watered,
      fertilised: facts.days_since_fertilised,
      repotted: facts.days_since_repotted
    },
    season: facts.season
  };
}

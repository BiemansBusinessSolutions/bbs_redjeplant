import { describe, expect, it } from 'vitest';
import { buildAdvice } from '../src/lib/advice/advice.ts';
import { RULES } from '../src/lib/advice/rules.ts';
import { MESSAGES } from '../src/lib/i18n/core.ts';
import type { CareProfile } from '../src/lib/plantdb/query.ts';

const moist: CareProfile = {
  water_need: 'high', soil_moisture: 'moist', light: 'bright_indirect', temp_min_c: 15, temp_max_c: 28,
  humidity: 'high', repot_interval_months: 12, fertilize_weeks: 2, toxicity_pets: 'none', toxicity_children: 'none',
  category: 'indoor', hardiness: 'tender', difficulty: 'easy', confidence: 'high'
};

describe('RULES', () => {
  it('bundles every shared rule file', () => {
    expect(RULES.map((r) => r.id)).toEqual(expect.arrayContaining(['repot.due', 'water.thirsty.moist_pref']));
  });
});

describe('buildAdvice', () => {
  it('ranks the care engine rules in summer', () => {
    const a = buildAdvice(moist, [{ type: 'watered', occurredAt: '2026-07-01T09:00:00+02:00' }], '2026-07-09');
    expect(a.urgent[0]?.rule_id).toBe('water.thirsty.moist_pref');
    expect(a.last.watered).toBe(8);
    expect(a.season).toBe('summer');
  });

  it('has nothing urgent in winter and says to water less', () => {
    const a = buildAdvice(moist, [{ type: 'watered', occurredAt: '2026-12-01T09:00:00+01:00' }], '2026-12-16');
    expect(a.urgent).toEqual([]);
    expect(a.tips.map((t) => t.key)).toContain('advice.water.winter');
  });

  it('says when repotting is due', () => {
    const a = buildAdvice(moist, [{ type: 'repotted', occurredAt: '2025-11-01T10:00:00+01:00' }], '2026-12-16');
    expect(a.urgent.map((u) => u.rule_id)).toEqual(['repot.due']);
  });

  it('copes with an empty care log', () => {
    const a = buildAdvice(moist, [], '2026-12-16');
    expect(a.urgent).toEqual([]);
    expect(a.last).toEqual({ watered: null, fertilised: null, repotted: null });
  });

  it('gives the feeding tip only in the growing season', () => {
    const keys = (today: string) => buildAdvice(moist, [], today).tips.map((t) => t.key);
    expect(keys('2026-05-01')).toContain('advice.feed.every_weeks');
    expect(keys('2026-12-16')).toContain('advice.feed.rest');
    expect(buildAdvice({ ...moist, fertilize_weeks: null }, [], '2026-05-01').tips.map((t) => t.key))
      .not.toContain('advice.feed.every_weeks');
  });

  it('says repot intervals in years when they are whole years', () => {
    const repot = (m: number) => buildAdvice({ ...moist, repot_interval_months: m }, [], '2026-12-16').tips.at(-1);
    expect(repot(12)).toEqual({ key: 'advice.repot.every_year', params: { years: 1 } });
    expect(repot(36)).toEqual({ key: 'advice.repot.every_years', params: { years: 3 } });
    expect(repot(18)).toEqual({ key: 'advice.repot.every_months', params: { months: 18 } });
  });

  it('only uses tip keys that exist in nl and en', () => {
    const keys = new Set<string>();
    for (const soil_moisture of ['dry_between', 'slightly_moist', 'moist'] as const) {
      for (const light of ['full_sun', 'bright_indirect', 'partial_shade', 'shade'] as const) {
        for (const today of ['2026-01-15', '2026-07-15']) {
          for (const repot_interval_months of [12, 18, 24]) {
            for (const t of buildAdvice({ ...moist, soil_moisture, light, repot_interval_months }, [], today).tips) keys.add(t.key);
          }
        }
      }
    }
    for (const key of keys) {
      expect(MESSAGES.nl[key], key).toBeTypeOf('string');
      expect(MESSAGES.en[key], key).toBeTypeOf('string');
    }
  });
});

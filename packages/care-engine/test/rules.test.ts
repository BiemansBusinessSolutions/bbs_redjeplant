import { describe, expect, it } from 'vitest';
import { computeFacts, evaluateRules } from '../src/index.ts';
import type { Rule } from '../src/index.ts';

const facts = computeFacts({
  profile: { water_need: 'medium', soil_moisture: 'moist', light: 'shade', repot_interval_months: 12 },
  events: [], symptoms: [], today: '2026-07-10',
});

const rule = (id: string, weight: number, when: Record<string, unknown>): Rule =>
  ({ id, weight, cause: 'cause.thirsty', actions: ['action.water_thoroughly'], when });

const always = { '===': [{ var: 'season' }, 'summer'] };
const never = { '===': [{ var: 'season' }, 'winter'] };

describe('evaluateRules', () => {
  it('sorts by weight desc then id asc', () => {
    const result = evaluateRules(facts, [rule('b.x', 50, always), rule('c.x', 90, always), rule('a.x', 50, always)]);
    expect(result.map((a) => a.rule_id)).toEqual(['c.x', 'a.x', 'b.x']);
  });

  it('non-matching rules omitted', () => {
    expect(evaluateRules(facts, [rule('a.x', 50, never)])).toEqual([]);
  });

  it('returns cause, actions and weight', () => {
    expect(evaluateRules(facts, [rule('a.x', 50, always)])).toEqual([
      { rule_id: 'a.x', cause: 'cause.thirsty', actions: ['action.water_thoroughly'], weight: 50 },
    ]);
  });
});

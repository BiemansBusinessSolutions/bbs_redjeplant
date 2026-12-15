import { describe, expect, it } from 'vitest';
import { validateRuleSafety } from '../src/index.ts';
import type { Rule } from '../src/index.ts';
import { loadAllRules } from './load-shared.ts';

const rule = (when: Record<string, unknown>): Rule =>
  ({ id: 'test.rule', weight: 50, cause: 'cause.thirsty', actions: ['action.water_thoroughly'], when });

describe('validateRuleSafety', () => {
  it('real rules are safe', () => {
    const rules = loadAllRules();
    expect(rules.length).toBeGreaterThan(0);
    for (const r of rules) expect(validateRuleSafety(r), r.id).toEqual([]);
  });

  it('unguarded comparison is flagged', () => {
    expect(validateRuleSafety(rule({ '>=': [{ var: 'days_since_watered' }, 7] }))).not.toEqual([]);
  });

  it('guard after comparison is flagged', () => {
    expect(validateRuleSafety(rule({ and: [
      { '>=': [{ var: 'days_since_watered' }, 7] },
      { '!==': [{ var: 'days_since_watered' }, null] },
    ] }))).not.toEqual([]);
  });

  it('guard for another fact does not count', () => {
    expect(validateRuleSafety(rule({ and: [
      { '!==': [{ var: 'days_since_repotted' }, null] },
      { '>=': [{ var: 'days_since_watered' }, 7] },
    ] }))).not.toEqual([]);
  });

  it('guarded comparison passes', () => {
    expect(validateRuleSafety(rule({ and: [
      { '!==': [{ var: 'days_since_watered' }, null] },
      { '>=': [{ var: 'days_since_watered' }, 7] },
    ] }))).toEqual([]);
  });

  it('comparison of non-nullable fact needs no guard', () => {
    expect(validateRuleSafety(rule({ '>=': [{ var: 'repot_interval_months' }, 12] }))).toEqual([]);
  });

  it('unknown operator is flagged', () => {
    expect(validateRuleSafety(rule({ '==': [1, 1] }))).not.toEqual([]);
  });
});

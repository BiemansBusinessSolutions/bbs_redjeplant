import { describe, expect, it } from 'vitest';
import { dueReminders, suggestInterval } from '../src/lib/pwa/reminders.ts';
import type { CareProfile } from '../src/lib/plantdb/query.ts';

const profile = { water_need: 'medium', fertilize_weeks: 4, repot_interval_months: 24 } as CareProfile;

describe('suggestInterval', () => {
  it('follows the shared table', () => {
    expect(suggestInterval('water', profile)).toBe(7);
    expect(suggestInterval('water', { ...profile, water_need: 'low' })).toBe(14);
    expect(suggestInterval('water', { ...profile, water_need: 'high' })).toBe(4);
    expect(suggestInterval('fertilise', profile)).toBe(28);
    expect(suggestInterval('fertilise', { ...profile, fertilize_weeks: null })).toBeNull();
    expect(suggestInterval('repot', profile)).toBe(720);
    expect(suggestInterval('water', undefined)).toBeNull();
  });
});

describe('dueReminders', () => {
  it('includes today and overdue ones', () => {
    const rs = [{ nextDueAt: '2026-12-15' }, { nextDueAt: '2026-12-16' }, { nextDueAt: '2026-12-17' }];
    expect(dueReminders(rs, '2026-12-16')).toEqual(rs.slice(0, 2));
  });
});

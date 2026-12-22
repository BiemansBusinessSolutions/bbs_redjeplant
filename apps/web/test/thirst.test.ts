import { describe, expect, it } from 'vitest';
import type { CareProfile } from '../src/lib/plantdb/query.ts';
import { thirst, thirstText } from '../src/lib/plants/thirst.ts';

const weekly = { water_need: 'medium' } as CareProfile;
const today = '2026-12-22';

describe('thirst', () => {
  it('counts down from the last watering at the pace of the species', () => {
    expect(thirst('2026-12-20', weekly, undefined, today)).toEqual({ days: 5, droop: 0 });
  });

  it('starts to droop on the day itself and hangs further when late, up to a limit', () => {
    const due = thirst('2026-12-15', weekly, undefined, today);
    const late = thirst('2026-12-11', weekly, undefined, today);
    const forgotten = thirst('2026-06-01', weekly, undefined, today);
    expect(due.days).toBe(0);
    expect(due.droop).toBeGreaterThan(0);
    expect(late.droop).toBeGreaterThan(due.droop);
    expect(forgotten.droop).toBe(0.85);
  });

  it('follows the reminder of the owner when there is one', () => {
    expect(thirst('2026-12-01', weekly, { nextDueAt: '2026-12-25', intervalDays: 30 }, today)).toEqual({ days: 3, droop: 0 });
  });

  it('stays upright when nothing is known', () => {
    expect(thirst(null, weekly, undefined, today)).toEqual({ days: null, droop: 0 });
    expect(thirst('2026-12-01', undefined, undefined, today)).toEqual({ days: null, droop: 0 });
  });
});

describe('thirstText', () => {
  it.each([[3, 'thirst.in_days'], [1, 'thirst.tomorrow'], [0, 'thirst.today'], [-2, 'thirst.late']])('%i days', (days, key) => {
    expect(thirstText({ days, droop: 0 })?.key).toBe(key);
  });
  it('says nothing when unknown', () => expect(thirstText({ days: null, droop: 0 })).toBeUndefined());
});

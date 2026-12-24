import { describe, expect, it } from 'vitest';
import type { CareProfile } from '../src/lib/plantdb/query.ts';
import type { Light } from '../src/lib/userdb/repo.ts';
import { thirst, thirstText } from '../src/lib/plants/thirst.ts';

const weekly = { water_need: 'medium' } as CareProfile;
const plant = (lastWateredAt: string | null, lastWetAt: string | null = null, waterIntervalDays: number | null = null, light: Light | null = null) => ({
  lastWateredAt, lastWetAt, waterIntervalDays,
  look: { potColour: null, potShape: null, potDecoration: null, potDecorationColour: null, potDiameterCm: null, heightCm: null, drawing: null, shownAs: null, light }
});
const today = '2026-12-22';

describe('thirst', () => {
  it('counts down from the last watering at the pace of the species', () => {
    expect(thirst(plant('2026-12-20'), weekly, undefined, today)).toEqual({ days: 5, wet: false, droop: 0 });
  });

  it('starts to droop on the day itself and hangs further when late, up to a limit', () => {
    const due = thirst(plant('2026-12-15'), weekly, undefined, today);
    const late = thirst(plant('2026-12-11'), weekly, undefined, today);
    const forgotten = thirst(plant('2026-06-01'), weekly, undefined, today);
    expect(due.days).toBe(0);
    expect(due.droop).toBeGreaterThan(0);
    expect(late.droop).toBeGreaterThan(due.droop);
    expect(forgotten.droop).toBe(0.85);
  });

  it('follows the reminder of the owner when there is one', () => {
    expect(thirst(plant('2026-12-01'), weekly, { nextDueAt: '2026-12-25', intervalDays: 30 }, today)).toEqual({ days: 3, wet: false, droop: 0 });
  });

  it('goes by the place, unless the owner chose a rhythm', () => {
    expect(thirst(plant('2026-12-20', null, null, 'shade'), weekly, undefined, today).days).toBe(9);
    expect(thirst(plant('2026-12-20', null, 4, 'shade'), weekly, undefined, today).days).toBe(2);
  });

  it('waits when the soil was still wet', () => {
    const wet = thirst(plant('2026-12-10', '2026-12-22T09:00:00+01:00'), weekly, undefined, today);
    expect(wet).toEqual({ days: 2, wet: true, droop: 0 });
    expect(thirstText(wet)?.key).toBe('thirst.feel_in_days');
    expect(thirstText({ ...wet, days: 1 })?.key).toBe('thirst.feel_tomorrow');
  });

  it('stays upright when nothing is known', () => {
    expect(thirst(plant(null), weekly, undefined, today)).toEqual({ days: null, wet: false, droop: 0 });
    expect(thirst(plant('2026-12-01'), undefined, undefined, today)).toEqual({ days: null, wet: false, droop: 0 });
  });
});

describe('thirstText', () => {
  it.each([[3, 'thirst.in_days'], [1, 'thirst.tomorrow'], [0, 'thirst.today'], [-2, 'thirst.late']])('%i days', (days, key) => {
    expect(thirstText({ days, wet: false, droop: 0 })?.key).toBe(key);
  });
  it('says nothing when unknown', () => expect(thirstText({ days: null, wet: false, droop: 0 })).toBeUndefined());
});

import vectors from '../../../shared/conformance/watering/watering.json' with { type: 'json' };
import { describe, expect, it } from 'vitest';
import type { CareProfile } from '../src/lib/plantdb/query.ts';
import { intervalsAfter } from '../src/lib/plants/species-change.ts';
import { rhythmOffer, suggestRhythm, tooDark, waterAmount, waterDue } from '../src/lib/plants/watering.ts';
import type { CareEventType, Light, ReminderKind } from '../src/lib/userdb/repo.ts';

describe('the shared watering vectors', () => {
  it.each(vectors.rhythm)('rhythm: $water_need, $light, $height_cm cm in a pot of $pot_diameter_cm cm', (v) => {
    const where = { light: v.light as Light | null, heightCm: v.height_cm, potDiameterCm: v.pot_diameter_cm };
    expect(suggestRhythm({ water_need: v.water_need as CareProfile['water_need'] }, where)).toMatchObject({ days: v.days, size: v.size });
  });

  it.each(vectors.too_dark)('too dark: needs $needs, stands in $stands', (v) => {
    expect(tooDark({ light: v.needs as Light }, v.stands as Light | null)).toBe(v.too_dark);
  });

  it.each(vectors.amount)('amount: $name in $pot_diameter_cm cm', (v) => {
    const care = { category: v.category, soil_moisture: v.soil_moisture } as CareProfile;
    expect(waterAmount({ scientificName: v.name, family: v.family, care }, v.pot_diameter_cm)).toBe(v.ml);
  });

  it.each(vectors.due)('due: $last_watered_at, wet $last_wet_at, every $interval_days', (v) => {
    expect(waterDue(v.last_watered_at, v.last_wet_at, v.interval_days)).toBe(v.due);
  });

  it.each(vectors.offer)('offer: $name', (v) => {
    const events = v.events.map((e) => ({ type: e.type as CareEventType, occurredAt: e.occurred_at }));
    expect(rhythmOffer(events, v.interval_days, v.since)).toEqual(v.offer);
  });

  it.each(vectors.species_change)('another species: $name', (v) => {
    const look = (light: string | null) => ({ light: light as Light | null, heightCm: null, potDiameterCm: null });
    const reminders = Object.entries(v.reminders).map(([kind, intervalDays]) => ({ kind: kind as ReminderKind, intervalDays }));
    const was = { plant: { waterIntervalDays: v.water_interval_days, look: look(v.light_was) }, care: (v.was ?? undefined) as CareProfile | undefined, reminders };
    expect(intervalsAfter(was, v.now as CareProfile, look(v.light))).toEqual(v.after);
  });
});

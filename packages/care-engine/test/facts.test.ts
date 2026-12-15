import { describe, expect, it } from 'vitest';
import { computeFacts } from '../src/index.ts';
import type { CareEventInput, CareProfileInput, FactsInput } from '../src/index.ts';

const profile: CareProfileInput = {
  water_need: 'medium',
  soil_moisture: 'slightly_moist',
  light: 'bright_indirect',
  repot_interval_months: 24,
};

const input = (events: CareEventInput[], today: string, symptoms: string[] = []): FactsInput =>
  ({ profile, events, symptoms, today });

describe('computeFacts', () => {
  it('uses local date not UTC', () => {
    expect(computeFacts(input([{ type: 'watered', occurred_at: '2026-01-30T20:00:00+01:00' }], '2026-02-01'))
      .days_since_watered).toBe(2);
    expect(computeFacts(input([{ type: 'watered', occurred_at: '2026-01-30T23:30:00-05:00' }], '2026-02-01'))
      .days_since_watered).toBe(2);
  });

  it('latest event wins regardless of order', () => {
    const facts = computeFacts(input([
      { type: 'watered', occurred_at: '2026-03-20T18:00:00+01:00' },
      { type: 'watered', occurred_at: '2026-03-01T09:00:00+01:00' },
    ], '2026-03-30'));
    expect(facts.days_since_watered).toBe(10);
  });

  it('future events ignored', () => {
    const facts = computeFacts(input([
      { type: 'watered', occurred_at: '2026-08-01T09:00:00+02:00' },
      { type: 'watered', occurred_at: '2026-07-01T09:00:00+02:00' },
    ], '2026-07-10'));
    expect(facts.days_since_watered).toBe(9);
  });

  it('only future events gives null', () => {
    const facts = computeFacts(input([{ type: 'watered', occurred_at: '2026-08-01T09:00:00+02:00' }], '2026-07-10'));
    expect(facts.days_since_watered).toBeNull();
  });

  it('null when no event', () => {
    const facts = computeFacts(input([{ type: 'watered', occurred_at: '2026-07-01T09:00:00+02:00' }], '2026-07-10'));
    expect(facts.days_since_repotted).toBeNull();
    expect(facts.days_since_fertilised).toBeNull();
  });

  it('season boundaries', () => {
    const season = (today: string) => computeFacts(input([], today)).season;
    expect(season('2026-02-28')).toBe('winter');
    expect(season('2026-03-01')).toBe('spring');
    expect(season('2026-06-01')).toBe('summer');
    expect(season('2026-08-31')).toBe('summer');
    expect(season('2026-09-01')).toBe('autumn');
    expect(season('2026-11-30')).toBe('autumn');
    expect(season('2026-12-01')).toBe('winter');
  });

  it('symptoms deduplicated and sorted', () => {
    const facts = computeFacts(input([], '2026-07-10', ['symptom.yellow_leaves', 'symptom.drooping', 'symptom.yellow_leaves']));
    expect(facts.symptoms).toEqual(['symptom.drooping', 'symptom.yellow_leaves']);
  });

  it('days across a year', () => {
    const facts = computeFacts(input([{ type: 'repotted', occurred_at: '2025-05-01T10:00:00+02:00' }], '2026-05-30'));
    expect(facts.days_since_repotted).toBe(394);
  });

  it('copies profile preferences', () => {
    const facts = computeFacts(input([], '2026-07-10'));
    expect(facts).toMatchObject({
      water_need: 'medium', soil_moisture_pref: 'slightly_moist', light_pref: 'bright_indirect', repot_interval_months: 24,
    });
  });
});

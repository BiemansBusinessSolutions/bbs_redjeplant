import { describe, expect, it } from 'vitest';
import { asWritten, daysAgo, localToday, photoAuthor } from '../src/lib/plants/format.ts';

describe('daysAgo', () => {
  it('counts the local date as written, not the UTC date', () => {
    expect(daysAgo('2026-01-30T00:30:00+01:00', '2026-01-30')).toBe(0);
    expect(daysAgo('2026-01-29T23:59:00+01:00', '2026-01-30')).toBe(1);
    expect(daysAgo('2026-07-02T00:15:00+02:00', '2026-07-02')).toBe(0);
  });

  it('counts across a year boundary', () => {
    expect(daysAgo('2025-12-31T12:00:00+01:00', '2026-01-02')).toBe(2);
  });
});

describe('localToday', () => {
  it('formats the local calendar date', () => {
    const d = new Date(2026, 0, 30, 0, 30);
    expect(localToday(d)).toBe('2026-01-30');
  });
});

describe('asWritten', () => {
  it('keeps the wall-clock time as written, whatever the device time zone', () => {
    const d = asWritten('2026-01-30T00:30:00+01:00');
    expect(d.toISOString()).toBe('2026-01-30T00:30:00.000Z');
    expect(asWritten('2026-07-02T23:15:00-02:30').toISOString()).toBe('2026-07-02T23:15:00.000Z');
  });
});

describe('photoAuthor', () => {
  it('takes the name out of an iNaturalist attribution', () => {
    expect(photoAuthor('(c) Suvarna Parbhoo Mohan, some rights reserved (CC BY-SA)')).toBe('Suvarna Parbhoo Mohan');
    expect(photoAuthor('(c) A. Gardener, no rights reserved (CC0)')).toBe('A. Gardener');
  });

  it('names nobody for an anonymous CC0 photo', () => {
    expect(photoAuthor('no rights reserved')).toBeUndefined();
  });

  it('keeps any other text', () => {
    expect(photoAuthor('Foto: Red je plant')).toBe('Foto: Red je plant');
  });
});

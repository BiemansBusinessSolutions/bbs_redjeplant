import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { sharedPath } from '../src/paths.ts';

const load = (lang: 'nl' | 'en'): Record<string, string> =>
  JSON.parse(readFileSync(sharedPath('i18n', `domain.${lang}.json`), 'utf8')) as Record<string, string>;

/** Care-event types, parsed from the CHECK constraint in the first user-DB migration. */
function careEventTypes(): string[] {
  const sql = readFileSync(sharedPath('user-db', 'migrations', '0001_init.sql'), 'utf8');
  const match = /type\s+TEXT NOT NULL CHECK \(type IN \(([^)]*)\)\)/.exec(sql);
  if (!match?.[1]) throw new Error('care_event type CHECK not found');
  return match[1].split(',').map((s) => s.trim().replace(/'/g, ''));
}

describe('domain vocabulary', () => {
  it('nl and en have identical key sets', () => {
    expect(Object.keys(load('nl')).sort()).toEqual(Object.keys(load('en')).sort());
  });

  it('no empty strings', () => {
    for (const lang of ['nl', 'en'] as const) {
      for (const [key, value] of Object.entries(load(lang))) {
        expect(value.trim(), `${lang}:${key}`).not.toBe('');
      }
    }
  });

  it('every care_event type has a key', () => {
    const types = careEventTypes();
    expect(types).toHaveLength(7);
    const nl = load('nl');
    for (const type of types) expect(nl, type).toHaveProperty([`care_event.${type}`]);
  });

  it('error.identify_unavailable nl copy is exact', () => {
    expect(load('nl')['error.identify_unavailable']).toBe('Online herkenning is nu niet beschikbaar');
  });
});

import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { sharedPath } from '../src/paths.ts';

const file = readFileSync(sharedPath('sync', 'plants.txt'), 'utf8');
const plants = file.trimEnd().split('\n');

const oneLetterApart = (a: string, b: string): boolean => {
  if (a.length === b.length) return [...a].filter((c, i) => c !== b[i]).length <= 1;
  const [short, long] = a.length < b.length ? [a, b] : [b, a];
  return long.length - short.length === 1 && [...long].some((_, i) => long.slice(0, i) + long.slice(i + 1) === short);
};

describe('the names of a plant code', () => {
  it('are never changed: a code would open another garden', () => {
    expect(createHash('sha256').update(file).digest('hex')).toBe('d9d744e1e4142ee787669bf4052457627fe75d7030783a2698abd4606e1e8380');
  });

  it('are 1024, in order, and unique in their first four letters', () => {
    expect(plants).toHaveLength(1024);
    expect(plants).toEqual([...plants].sort());
    expect(plants.filter((p) => !/^[A-Z][a-z]{3,9}$/.test(p))).toEqual([]);
    expect(new Set(plants.map((p) => p.slice(0, 4))).size).toBe(1024);
  });

  it('differ in more than one letter', () => {
    const close = plants.flatMap((a, i) => plants.slice(i + 1).filter((b) => oneLetterApart(a.toLowerCase(), b.toLowerCase())).map((b) => `${a} ${b}`));
    expect(close).toEqual([]);
  });
});

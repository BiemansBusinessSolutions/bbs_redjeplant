import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { v5, v7 } from 'uuid';
import { sharedPath } from '../src/paths.ts';
import { UUID_V7_PATTERN } from '../src/ids.ts';

const readJson = <T>(...segments: string[]): T =>
  JSON.parse(readFileSync(sharedPath(...segments), 'utf8')) as T;

interface V5Vectors { namespace: string; cases: { name: string; uuid: string }[] }
interface V7Vectors { pattern: string; valid: string[]; invalid: string[] }

describe('identifiers', () => {
  it('uuidv5 vectors reproduce', () => {
    const vectors = readJson<V5Vectors>('conformance', 'ids', 'uuidv5.json');
    for (const c of vectors.cases) {
      expect(v5(c.name, vectors.namespace)).toBe(c.uuid);
    }
  });

  it('uuidv7 format vectors', () => {
    const vectors = readJson<V7Vectors>('conformance', 'ids', 'uuidv7-format.json');
    expect(UUID_V7_PATTERN.source).toBe(vectors.pattern);
    for (const id of vectors.valid) expect(UUID_V7_PATTERN.test(id)).toBe(true);
    for (const id of vectors.invalid) expect(UUID_V7_PATTERN.test(id)).toBe(false);
  });

  it('generated v7 matches regex', () => {
    for (let i = 0; i < 100; i++) expect(UUID_V7_PATTERN.test(v7())).toBe(true);
  });
});

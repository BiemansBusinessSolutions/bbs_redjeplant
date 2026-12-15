import { readdirSync, readFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import type { Facts, FactsInput, Rule } from '../src/index.ts';

const shared = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..', '..', 'shared');

const readJson = <T>(path: string): T => JSON.parse(readFileSync(path, 'utf8')) as T;

export function loadAllRules(): Rule[] {
  const dir = join(shared, 'care-rules', 'rules');
  return readdirSync(dir).filter((f) => f.endsWith('.json')).sort()
    .flatMap((f) => readJson<{ rules: Rule[] }>(join(dir, f)).rules);
}

export interface Vector { name: string; input: FactsInput; expected_facts: Facts; expected_advice: string[] }

export function loadVectors(): Vector[] {
  const dir = join(shared, 'conformance', 'care-engine');
  return readdirSync(dir).filter((f) => f.endsWith('.json')).sort()
    .map((f) => readJson<Vector>(join(dir, f)));
}

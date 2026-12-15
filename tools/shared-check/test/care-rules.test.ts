import { readdirSync, readFileSync } from 'node:fs';
import { Ajv2020 } from 'ajv/dist/2020.js';
import { describe, expect, it } from 'vitest';
import { sharedPath } from '../src/paths.ts';

interface Rule { id: string; cause: string; actions: string[]; when: unknown }
const readJson = <T>(...p: string[]): T => JSON.parse(readFileSync(sharedPath(...p), 'utf8')) as T;
const ruleFiles = readdirSync(sharedPath('care-rules', 'rules')).filter((f) => f.endsWith('.json')).sort();
const allRules = (): Rule[] => ruleFiles.flatMap((f) => readJson<{ rules: Rule[] }>('care-rules', 'rules', f).rules);
const vocabulary = readJson<Record<string, string>>('i18n', 'domain.nl.json');

/** All string literals starting with "symptom." anywhere inside a JSON value. */
function symptomKeys(value: unknown): string[] {
  if (typeof value === 'string') return value.startsWith('symptom.') ? [value] : [];
  if (Array.isArray(value)) return value.flatMap(symptomKeys);
  if (value && typeof value === 'object') return Object.values(value).flatMap(symptomKeys);
  return [];
}

describe('care rules', () => {
  it('rule files match schema', () => {
    const validate = new Ajv2020({ allErrors: true }).compile(readJson('care-rules', 'rule.schema.json'));
    for (const f of ruleFiles) {
      expect(validate(readJson('care-rules', 'rules', f)), `${f}: ${JSON.stringify(validate.errors)}`).toBe(true);
    }
  });

  it('rule ids unique across files', () => {
    const ids = allRules().map((r) => r.id);
    expect(new Set(ids).size).toBe(ids.length);
  });

  it('every cause/action key exists in domain.nl.json', () => {
    for (const r of allRules()) {
      for (const key of [r.cause, ...r.actions]) expect(vocabulary, `${r.id}: ${key}`).toHaveProperty([key]);
    }
  });

  it('every symptom key used in rules or vectors exists', () => {
    const dir = sharedPath('conformance', 'care-engine');
    const used = [
      ...allRules().flatMap((r) => symptomKeys(r.when)),
      ...readdirSync(dir).flatMap((f) => symptomKeys(JSON.parse(readFileSync(`${dir}/${f}`, 'utf8')))),
    ];
    expect(used.length).toBeGreaterThan(0);
    for (const key of used) expect(vocabulary, key).toHaveProperty([key]);
  });

  it('vector facts match facts schema', () => {
    const validate = new Ajv2020({ allErrors: true }).compile(readJson('care-rules', 'facts.schema.json'));
    const dir = sharedPath('conformance', 'care-engine');
    for (const f of readdirSync(dir)) {
      const v = JSON.parse(readFileSync(`${dir}/${f}`, 'utf8')) as { expected_facts: unknown };
      expect(validate(v.expected_facts), `${f}: ${JSON.stringify(validate.errors)}`).toBe(true);
    }
  });
});

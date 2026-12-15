import { describe, expect, it } from 'vitest';
import { computeFacts, evaluateRules } from '../src/index.ts';
import { loadAllRules, loadVectors } from './load-shared.ts';

const rules = loadAllRules();
const vectors = loadVectors();

describe('care-engine conformance vectors', () => {
  it('has vectors', () => expect(vectors.length).toBe(8));

  for (const v of vectors) {
    it(v.name, () => {
      const facts = computeFacts(v.input);
      expect(facts).toEqual(v.expected_facts);
      expect(evaluateRules(facts, rules).map((a) => a.rule_id)).toEqual(v.expected_advice);
    });
  }
});

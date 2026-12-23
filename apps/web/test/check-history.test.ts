import { describe, expect, it } from 'vitest';
import vectors from '../../../shared/conformance/checks/history.json' with { type: 'json' };
import { followUp, knownAnswers, review, type Advice, type PastCheck } from '../src/lib/check/history.ts';

describe('earlier plant checks (shared vectors)', () => {
  it.each(vectors.review)('advice: $name', (v) => {
    expect(review({ result: v.result, causes: v.causes } as Advice, v.symptom, v.answers as [string, string][], v.past as PastCheck[], v.today)).toEqual(v.expect);
  });
  it.each(vectors.known)('known: $name', (v) => {
    expect(knownAnswers(v.light, (v.events as string[][]).map(([type, occurred_at]) => ({ type: type!, occurred_at: occurred_at! })), v.today)).toEqual(v.expect);
  });
  it.each(vectors.follow_up)('asks again: $name', (v) => {
    expect(followUp(v.past as PastCheck[], v.today)?.id ?? null).toBe(v.expect);
  });
});

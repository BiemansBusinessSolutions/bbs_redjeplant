import { describe, expect, it } from 'vitest';
import { byScore, intoColumns, Votes } from '../src/lib/plants/votes.ts';

function setup(status = 200) {
  const kept = new Map<string, string>();
  const sent: { url: string; voter: string; vote: number }[] = [];
  const store = { getItem: (k: string) => kept.get(k) ?? null, setItem: (k: string, v: string) => void kept.set(k, v) };
  const doFetch = (async (url: string, init: RequestInit) => {
    sent.push({ url, ...JSON.parse(String(init.body)) });
    return new Response('{}', { status });
  }) as typeof fetch;
  return { votes: new Votes(store, doFetch), sent };
}

describe('votes', () => {
  it('uses one number for one photo, and another for the next', async () => {
    const { votes, sent } = setup();
    await votes.vote('a', 1);
    await votes.vote('a', 0);
    await votes.vote('b', -1);
    expect(sent[0]).toMatchObject({ url: '/v1/gallery/votes/a', vote: 1, voter: expect.stringMatching(/^[0-9a-f]{32}$/) });
    expect(sent[1]!.voter).toBe(sent[0]!.voter);
    expect(sent[2]!.voter).not.toBe(sent[0]!.voter);
    expect([votes.mine('a'), votes.mine('b'), votes.mine('c')]).toEqual([0, -1, 0]);
  });

  it('stays as it was when the server does not take the vote', async () => {
    const { votes } = setup(429);
    await expect(votes.vote('a', 1)).rejects.toThrow('429');
    expect(votes.mine('a')).toBe(0);
  });

  it('is kept before the server answers, with its number', async () => {
    const { votes, sent } = setup();
    const first = votes.vote('a', 1);
    expect(votes.mine('a')).toBe(1);
    await Promise.all([first, votes.vote('a', 0)]);
    expect(sent[1]!.voter).toBe(sent[0]!.voter);
    expect(votes.mine('a')).toBe(0);
  });

  it('has no scores when the server cannot be reached', async () => {
    const down = new Votes({ getItem: () => null, setItem: () => {} }, () => Promise.reject(new Error('offline')));
    expect(await down.scores('s')).toEqual({});
  });
});

describe('the order of the photos', () => {
  it('is by score, and otherwise as it was', () => {
    const photos = ['a', 'b', 'c', 'd'].map((id) => ({ id }));
    expect(byScore(photos, { c: 2, a: -1 }).map((p) => p.id)).toEqual(['c', 'b', 'd', 'a']);
  });

  it('starts at the top of the columns', () => {
    const photo = (id: string, height: number) => ({ id, width: 100, height });
    const columns = intoColumns([photo('a', 200), photo('b', 100), photo('c', 50), photo('d', 100)], 2);
    expect(columns.map((c) => c.map((p) => p.id))).toEqual([['a'], ['b', 'c', 'd']]);
  });
});

import { describe, expect, it } from 'vitest';
import { branch, camera, COSTS, depth, droop, shown, STEPS, VIEWS } from '../src/lib/costs/story.ts';
import { DRAWN } from '../src/lib/draw/species.ts';
import { MESSAGES } from '../src/lib/i18n/core.ts';

const last = STEPS.length - 1;

describe('where the money goes', () => {
  it('names no amounts, shares or companies', () => {
    for (const messages of Object.values(MESSAGES)) {
      for (const [key, text] of Object.entries(messages)) {
        if (key.startsWith('costs.')) expect(text, key).not.toMatch(/\d|€|%|procent|percent|google|apple|stripe|infomaniak|claude/i);
      }
    }
  });

  it('waters each cost at its own step, and not before', () => {
    for (const { step } of COSTS) {
      const i = STEPS.indexOf(step);
      expect(droop(step, i - 0.4)).toBeGreaterThan(0.8);
      expect(branch(step, i)).toBe(1);
      expect(droop(step, i)).toBe(0);
    }
    expect(droop('rest', last)).toBe(0);
  });

  it('lets the money only run down', () => {
    let before = 0;
    for (let p = 0; p <= last; p += 0.05) {
      expect(depth(p)).toBeGreaterThanOrEqual(before);
      before = depth(p);
    }
  });

  it('keeps what a step is about in view, on a phone and on a computer', () => {
    for (const [w, h] of [[354, 440], [640, 800]] as const) {
      STEPS.forEach((step, i) => {
        const c = camera(i, w, h);
        const v = VIEWS[step];
        expect(c.scale * v.w).toBeLessThanOrEqual(w + 0.01);
        expect(c.scale * v.h).toBeLessThanOrEqual(h + 0.01);
        expect(c.x).toBeCloseTo(v.x + v.w / 2);
      });
    }
  });

  it('shows one text at a time', () => {
    for (let p = 0; p <= last; p += 0.05) expect(STEPS.filter((_, i) => shown(i, p) > 0).length).toBeLessThanOrEqual(1);
  });

  it('only uses plants that have a drawing of their own', () => {
    for (const { species } of COSTS) expect(DRAWN).toContain(species);
  });
});

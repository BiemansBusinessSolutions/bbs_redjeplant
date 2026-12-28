import { describe, expect, it } from 'vitest';
import { between, shrunk } from '../src/lib/ui/mascot.svelte.ts';

const big = { left: 20, top: 90, width: 100 };
const small = { left: 18, top: 8, width: 50 };

describe('the mascot between the page and the header', () => {
  it('stands in its place on the page before anyone scrolls, and in the header at the end', () => {
    expect(between(big, small, shrunk(0, 200))).toEqual({ left: 2, top: 82, width: 100 });
    expect(between(big, small, shrunk(200, 200))).toEqual({ left: 0, top: 0, width: 50 });
  });

  it('shrinks steadily, and is there before its place has left the screen for long', () => {
    const steps = [0, 50, 100, 150, 200].map((y) => shrunk(y, 200));
    expect(steps).toEqual(steps.toSorted((a, b) => a - b));
    expect(shrunk(300, 900)).toBe(1);
    expect(shrunk(-40, 200)).toBe(0);
  });
});

// The mascot stands big next to the question on the plant guide. While people scroll it shrinks into the header, where
// it stands on every other page. It is one picture, in the header (Brand.svelte); the guide only keeps its place free.

/** How wide the picture is drawn. It is only ever scaled down from this, so that it stays sharp. */
export const DRAWN = 200;

/** Scrolling this far brings it to the header, in pixels. */
const SHORTEST = 140;
const LONGEST = 300;

export interface Box {
  left: number;
  top: number;
  width: number;
}

/** How far it is on its way to the header, from 0 to 1. `room` is how far its place is from leaving the screen. */
export function shrunk(scrolled: number, room: number): number {
  const p = Math.min(1, Math.max(0, scrolled / Math.min(LONGEST, Math.max(SHORTEST, room))));
  // Quick at first: it has to be small before it comes past the name in the header.
  return 1 - (1 - p) ** 2;
}

/** The transform that puts the picture between its place on the page and the one in the header. */
export function between(big: Box, small: Box, p: number): string {
  const mix = (a: number, b: number) => a + (b - a) * p;
  const x = mix(big.left - small.left, 0);
  const y = mix(big.top - small.top, 0);
  return `translate(${x.toFixed(1)}px, ${y.toFixed(1)}px) scale(${(mix(big.width, small.width) / DRAWN).toFixed(4)})`;
}

class Mascot {
  /** Its big place, on the pages that have one. */
  place = $state.raw<Element | undefined>(undefined);

  /** For `{@attach}` on the element that keeps the place free. */
  standsHere = (node: Element): (() => void) => {
    this.place = node;
    return () => {
      if (this.place === node) this.place = undefined;
    };
  };
}

export const mascot = new Mascot();

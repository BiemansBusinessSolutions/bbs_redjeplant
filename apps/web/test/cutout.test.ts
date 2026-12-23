import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { best, BYTES, part, tapped, visible, type Mask } from '../src/lib/cutout/mask.ts';
import { fromBase64, toBase64 } from '../src/lib/userdb/base64.ts';

interface Vectors {
  width: number;
  height: number;
  masks: { tenths: number[]; iou: number }[];
  cutout: string;
  taps: { x: number; y: number; part: string; cutout: string }[];
}
const vectors = JSON.parse(readFileSync(new URL('../../../shared/conformance/cutout/cutout.json', import.meta.url), 'utf8')) as Vectors;
const { width, height } = vectors;
const masks: Mask[] = vectors.masks.map(({ tenths, iou }) => ({ width, height, iou, logits: Float32Array.from(tenths, (t) => t / 10) }));

describe('cutting a plant out (shared/conformance/cutout)', () => {
  const cutout = best(masks)!;

  it('chooses and cleans the same area', () => expect(toBase64(cutout)).toBe(vectors.cutout));

  it.each(vectors.taps)('adds or takes away the part at $x, $y', (tap) => {
    const area = part(masks, tap.x, tap.y) ?? new Uint8Array(BYTES);
    expect(toBase64(area)).toBe(tap.part);
    expect(toBase64(tapped(cutout, area, tap.x, tap.y))).toBe(tap.cutout);
  });

  it('finds nothing in a mask without a plant', () => {
    const none = [{ width, height, iou: 0.9, logits: new Float32Array(width * height).fill(-5) }];
    expect(best(none)).toBeUndefined();
    expect(part(none, 0.5, 0.5)).toBeUndefined();
  });

  it('shows what is in the cut-out, and where that is', () => {
    const half = new Uint8Array(BYTES).fill(0xff, BYTES / 2);
    const { alpha, box } = visible(half);
    expect(box).toEqual({ left: 0, top: 0.5, right: 1, bottom: 1 });
    expect([alpha[0], alpha.at(-1)]).toEqual([0, 255]);
    expect(visible(fromBase64(vectors.cutout)).box.left).toBeGreaterThan(0);
  });
});

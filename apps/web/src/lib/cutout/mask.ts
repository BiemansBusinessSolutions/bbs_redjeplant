// Which part of a photo is the plant: from the numbers of the model to 256 x 256 bits (shared/cutout/README.md).
// The Android app does the same (core/cutout/Cutout.kt); shared/conformance/cutout/ compares both.

/** One mask of the model: positive on the plant. */
export interface Mask { width: number; height: number; logits: Float32Array; iou: number }
/** The pixels that count, 1 or 0. */
interface Area { width: number; height: number; on: Uint8Array }

export const SIDE = 256;
export const BYTES = (SIDE * SIDE) / 8;

export const isOn = (cutout: Uint8Array, x: number, y: number): boolean => (cutout[(y * SIDE + x) >> 3]! & (0x80 >> (x & 7))) !== 0;
const isEmpty = (cutout: Uint8Array): boolean => cutout.every((byte) => byte === 0);

function smooth({ width, height, logits }: Mask): Float32Array {
  const blur = (from: Float32Array, length: number, step: number, lines: number, lineStep: number): Float32Array => {
    const to = new Float32Array(from.length);
    for (let line = 0; line < lines; line++) {
      const at = (i: number) => from[line * lineStep + Math.min(length - 1, Math.max(0, i)) * step]!;
      for (let i = 0; i < length; i++) to[line * lineStep + i * step] = (at(i - 2) + 4 * at(i - 1) + 6 * at(i) + 4 * at(i + 1) + at(i + 2)) / 16;
    }
    return to;
  };
  return blur(blur(logits, width, 1, height, width), height, width, width, 1);
}

/** Numbers the areas of pixels that touch by a side, from 1; `sizes[n]` is the size of area n. */
function areas({ width, height, on }: Area): { labels: Int32Array; sizes: number[] } {
  const labels = new Int32Array(on.length);
  const sizes = [0];
  const todo: number[] = [];
  for (let start = 0; start < on.length; start++) {
    if (!on[start] || labels[start]) continue;
    const label = sizes.length;
    let size = 0;
    const visit = (i: number) => {
      if (on[i] && !labels[i]) {
        labels[i] = label;
        todo.push(i);
      }
    };
    visit(start);
    while (todo.length) {
      const i = todo.pop()!;
      const x = i % width;
      size++;
      if (x > 0) visit(i - 1);
      if (x < width - 1) visit(i + 1);
      if (i >= width) visit(i - width);
      if (i < width * (height - 1)) visit(i + width);
    }
    sizes.push(size);
  }
  return { labels, sizes };
}

function withoutSmall(area: Area, least: (largest: number) => number): Area {
  const { labels, sizes } = areas(area);
  const min = least(sizes.reduce((a, b) => Math.max(a, b), 0));
  return { ...area, on: area.on.map((on, i) => (on && sizes[labels[i]!]! >= min ? 1 : 0)) };
}

const inverse = (area: Area): Area => ({ ...area, on: area.on.map((on) => 1 - on) });
const filled = (area: Area): Area => inverse(withoutSmall(inverse(area), () => 25));

function count(values: Float32Array, above: number): number {
  let n = 0;
  for (const value of values) if (value > above) n++;
  return n;
}
/** How little the area depends on where the border is drawn. */
const sure = (smoothed: Float32Array, margin: number): number => count(smoothed, margin) / Math.max(1, count(smoothed, -margin));
const share = ({ on }: Area): number => on.reduce((n, value) => n + value, 0) / on.length;

function score(smoothed: Float32Array, area: Area, iou: number): number {
  const { width, height, on } = area;
  let [top, left, right] = [0, 0, 0];
  for (let x = 0; x < width; x++) top += on[x]!;
  for (let y = 0; y < height; y++) {
    left += on[y * width]!;
    right += on[(y + 1) * width - 1]!;
  }
  const part = share(area);
  return sure(smoothed, 2) + 0.5 * iou - 0.2 * (top / width + (left + right) / height) + 0.3 * Math.min(part, 0.4) - (part < 0.1 || part > 0.75 ? 0.6 : 0);
}

function stretched({ width, height, on }: Area): Uint8Array {
  const bits = new Uint8Array(BYTES);
  for (let y = 0; y < SIDE; y++) {
    const row = Math.floor((y * height) / SIDE) * width;
    for (let x = 0; x < SIDE; x++) if (on[row + Math.floor((x * width) / SIDE)]) bits[(y * SIDE + x) >> 3]! |= 0x80 >> (x & 7);
  }
  return bits;
}

function highest(masks: Mask[], judge: (mask: Mask, smoothed: Float32Array) => { area: Area; value: number } | undefined): Uint8Array | undefined {
  let top: { area: Area; value: number } | undefined;
  for (const mask of masks) {
    const found = judge(mask, smooth(mask));
    if (found && (!top || found.value > top.value)) top = found;
  }
  const bits = top && stretched(top.area);
  return bits && !isEmpty(bits) ? bits : undefined;
}

/** The plant, of all masks of all prompts; undefined when there is none to be found. */
export const best = (masks: Mask[]): Uint8Array | undefined =>
  highest(masks, (mask, smoothed) => {
    const area = filled(withoutSmall({ ...mask, on: Uint8Array.from(smoothed, (v) => (v > 1 ? 1 : 0)) }, (largest) => 0.05 * largest));
    return { area, value: score(smoothed, area, mask.iou) };
  });

/** What belongs to the point (fractions of the photo), of the masks for that point. */
export const part = (masks: Mask[], x: number, y: number): Uint8Array | undefined =>
  highest(masks, (mask, smoothed) => {
    const { width, height, iou } = mask;
    const all: Area = { width, height, on: Uint8Array.from(smoothed, (v) => (v > 0.5 ? 1 : 0)) };
    const { labels } = areas(all);
    const label = labels[Math.min(height - 1, Math.floor(y * height)) * width + Math.min(width - 1, Math.floor(x * width))]!;
    if (!label) return undefined;
    const area = filled({ ...all, on: Uint8Array.from(labels, (l) => (l === label ? 1 : 0)) });
    return { area, value: sure(smoothed, 1.5) + 0.3 * iou + 0.2 * Math.min(1, 4 * share(area)) };
  });

/** Adds the part that was tapped, or takes it away when that point was in the cut-out. */
export function tapped(cutout: Uint8Array, area: Uint8Array, x: number, y: number): Uint8Array {
  const at = (value: number) => Math.min(SIDE - 1, Math.floor(value * SIDE));
  if (!isOn(cutout, at(x), at(y))) return cutout.map((byte, i) => byte | area[i]!);
  const on = (px: number, py: number) => px >= 0 && py >= 0 && px < SIDE && py < SIDE && isOn(area, px, py);
  const left = cutout.slice();
  for (let py = 0; py < SIDE; py++) {
    for (let px = 0; px < SIDE; px++) {
      if (on(px, py) || on(px - 1, py) || on(px + 1, py) || on(px, py - 1) || on(px, py + 1)) left[(py * SIDE + px) >> 3]! &= ~(0x80 >> (px & 7));
    }
  }
  return left;
}

/** How visible each pixel is, 0 to 255, with a soft edge; and the box around what is visible, as fractions of the photo. */
export function visible(cutout: Uint8Array): { alpha: Uint8ClampedArray<ArrayBuffer>; box: { left: number; top: number; right: number; bottom: number } } {
  const logits = new Float32Array(SIDE * SIDE);
  let [left, top, right, bottom] = [SIDE, SIDE, 0, 0];
  for (let y = 0; y < SIDE; y++) {
    for (let x = 0; x < SIDE; x++) {
      if (!isOn(cutout, x, y)) continue;
      logits[y * SIDE + x] = 1;
      [left, top, right, bottom] = [Math.min(left, x), Math.min(top, y), Math.max(right, x + 1), Math.max(bottom, y + 1)];
    }
  }
  const alpha = new Uint8ClampedArray(SIDE * SIDE);
  smooth({ width: SIDE, height: SIDE, logits, iou: 0 }).forEach((v, i) => (alpha[i] = ((v - 0.35) / 0.4) * 255));
  return { alpha, box: right ? { left: left / SIDE, top: top / SIDE, right: right / SIDE, bottom: bottom / SIDE } : { left: 0, top: 0, right: 1, bottom: 1 } };
}

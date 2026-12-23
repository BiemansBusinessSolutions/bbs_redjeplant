import { describe, expect, it } from 'vitest';
import { fit } from '../src/lib/photo/shrink.ts';
import { fromBase64, toBase64 } from '../src/lib/userdb/base64.ts';

describe('the size of a stored photo', () => {
  it.each([
    [4000, 3000, 1024, 768],
    [3000, 4000, 768, 1024],
    [640, 480, 640, 480],
    [9000, 3, 1024, 1]
  ])('%i x %i becomes %i x %i', (w, h, width, height) => expect(fit(w, h)).toEqual({ width, height }));
});

it('base64 keeps every byte', () => {
  const bytes = Uint8Array.from({ length: 100_001 }, (_, i) => i * 7);
  expect(fromBase64(toBase64(bytes))).toEqual(bytes);
  expect(toBase64(bytes)).toBe(Buffer.from(bytes).toString('base64'));
});

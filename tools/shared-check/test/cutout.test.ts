import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { expect, it } from 'vitest';
import { sharedPath } from '../src/paths.ts';

const read = (name: string) => readFileSync(sharedPath('cutout', name));

it('the cut-out models are the files that model.json names', () => {
  const { files } = JSON.parse(read('model.json').toString()) as { files: Record<string, string> };
  expect(Object.keys(files)).toEqual(['encoder.onnx', 'decoder.onnx']);
  for (const [name, sha] of Object.entries(files)) expect(createHash('sha384').update(read(name)).digest('hex'), name).toBe(sha);
});

import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { sharedPath } from '../src/paths.ts';

const facts = JSON.parse(readFileSync(sharedPath('icons', 'facts.json'), 'utf8')) as {
  colors: Record<string, string>;
  icons: Record<string, { d: string; fill: string }[]>;
};
const actions = JSON.parse(readFileSync(sharedPath('icons', 'actions.json'), 'utf8')) as { icons: Record<string, string[]> };
const schema = readFileSync(sharedPath('plant-db', 'schema.sql'), 'utf8');

/** The values a care_profile column allows, parsed from its CHECK constraint. */
function values(column: string): string[] {
  const match = new RegExp(`CHECK \\(${column} IN \\(([^)]*)\\)`).exec(schema);
  if (!match?.[1]) throw new Error(`${column} CHECK not found`);
  return match[1].split(',').map((s) => s.trim().replaceAll("'", ''));
}

function luminance(hex: string): number {
  const [r, g, b] = [1, 3, 5].map((i) => {
    const c = parseInt(hex.slice(i, i + 2), 16) / 255;
    return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  }) as [number, number, number];
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

describe('fact icons', () => {
  it('has an icon for every value the plant data can hold, and no others', () => {
    const wanted = [
      ...values('toxicity_pets').map((v) => `pets.${v}`), ...values('toxicity_children').map((v) => `people.${v}`),
      ...values('light').map((v) => `light.${v}`), ...values('water_need').map((v) => `water.${v}`)
    ];
    expect(Object.keys(facts.icons).sort()).toEqual(wanted.sort());
  });

  it('uses only named colours and the path commands every app can draw', () => {
    for (const [name, paths] of Object.entries(facts.icons)) {
      for (const { d, fill } of paths) {
        expect(facts.colors, name).toHaveProperty(fill);
        expect(d, name).toMatch(/^M[MLHVCAZ\d. -]+$/);
      }
    }
  });

  it('keeps the first shape at least 3:1 against its ground (WCAG 1.4.11)', () => {
    for (const [name, paths] of Object.entries(facts.icons)) {
      const ground = luminance(facts.colors[paths[0]!.fill]!);
      const shape = luminance(facts.colors[paths.find((p) => ['ink', 'white', 'water'].includes(p.fill))!.fill]!);
      const ratio = (Math.max(ground, shape) + 0.05) / (Math.min(ground, shape) + 0.05);
      expect(ratio, name).toBeGreaterThanOrEqual(3);
    }
  });
});

describe('action icons', () => {
  it('are lines that every app can draw', () => {
    for (const [name, paths] of Object.entries(actions.icons)) {
      expect(name).toMatch(/^[a-z]+$/);
      expect(paths.length, name).toBeGreaterThan(0);
      for (const d of paths) expect(d, name).toMatch(/^[Mm][MLHVCSQAZmlhvcsqaz\d., -]+$/);
    }
  });
});

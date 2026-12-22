import { existsSync, readFileSync, rmSync } from 'node:fs';
import { pathToFileURL } from 'node:url';
import StyleDictionary from 'style-dictionary';
import { beforeAll, describe, expect, it } from 'vitest';
import { sharedPath } from '../src/paths.ts';

type Leaf = { $value: string };
const tokens = JSON.parse(readFileSync(sharedPath('design-tokens', 'tokens.json'), 'utf8')) as {
  color: Record<'light' | 'dark', Record<string, Leaf>>;
};
const distDir = sharedPath('design-tokens', 'dist');

/** WCAG 2.x relative luminance of a #rrggbb colour. */
function luminance(hex: string): number {
  const [r, g, b] = [1, 3, 5].map((i) => {
    const c = parseInt(hex.slice(i, i + 2), 16) / 255;
    return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  }) as [number, number, number];
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

function contrast(a: string, b: string): number {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x) as [number, number];
  return (hi + 0.05) / (lo + 0.05);
}

const PAIRS: [string, string][] = [
  ['text', 'background'], ['text-muted', 'background'], ['on-primary', 'primary'],
  ['primary', 'background'], ['primary', 'surface'], ['warning', 'surface'], ['warning', 'background'],
  ['on-brand', 'brand'], ['on-accent', 'accent'], ['on-shelf', 'shelf'], ['text', 'stage'], ['text', 'stage-floor'], ['text', 'floor'],
  ['text-muted', 'surface'], ['text-muted', 'stage'],
];

describe('design tokens', () => {
  beforeAll(async () => {
    rmSync(distDir, { recursive: true, force: true });
    const configUrl = pathToFileURL(sharedPath('design-tokens', 'style-dictionary.config.mjs')).href;
    const { default: config } = (await import(configUrl)) as { default: ConstructorParameters<typeof StyleDictionary>[0] };
    await new StyleDictionary(config).buildAllPlatforms();
  });

  it('WCAG AA contrast', () => {
    for (const mode of ['light', 'dark'] as const) {
      const c = tokens.color[mode];
      for (const [fg, bg] of PAIRS) {
        const ratio = contrast(c[fg]!.$value, c[bg]!.$value);
        expect(ratio, `${mode} ${fg} on ${bg} = ${ratio.toFixed(2)}`).toBeGreaterThanOrEqual(4.5);
      }
    }
  });

  it('css output contains primary', () => {
    const css = readFileSync(`${distDir}/tokens.css`, 'utf8');
    expect(css).toMatch(/--rjp-color-light-primary:\s*#2a1240/i);
    expect(css).toMatch(/--rjp-color-dark-primary:\s*#e4dafa/i);
  });

  it('swift output declares RJPTokens', () => {
    expect(existsSync(`${distDir}/Tokens.swift`)).toBe(true);
    expect(readFileSync(`${distDir}/Tokens.swift`, 'utf8')).toMatch(/class RJPTokens/);
  });

  it('swift dimensions keep their pixel values', () => {
    const swift = readFileSync(`${distDir}/Tokens.swift`, 'utf8');
    expect(swift).toMatch(/spacingLg = CGFloat\(24(\.0+)?\)/);
    expect(swift).toMatch(/radiusMd = CGFloat\(16(\.0+)?\)/);
  });

  it('css dimensions keep px', () => {
    expect(readFileSync(`${distDir}/tokens.css`, 'utf8')).toMatch(/--rjp-spacing-lg:\s*24px/);
  });
});

import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';

// The web manifest feeds the installed PWA and the Google Play app (Bubblewrap reads it), which both
// need PNG icons, including a maskable one. Every icon it lists must exist with the size it declares.
const STATIC = new URL('../static/', import.meta.url);

interface Icon {
  src: string;
  sizes: string;
  type: string;
  purpose?: string;
}

const manifest = JSON.parse(readFileSync(new URL('manifest.webmanifest', STATIC), 'utf8')) as { icons: Icon[] };

function pngSize(file: Buffer): [number, number] {
  expect(file.subarray(1, 4).toString('latin1')).toBe('PNG');
  return [file.readUInt32BE(16), file.readUInt32BE(20)];
}

describe('web manifest icons', () => {
  it('lists a 192 and a 512 PNG, and a maskable 512 PNG', () => {
    const png = manifest.icons.filter((i) => i.type === 'image/png');
    expect(png.some((i) => i.sizes === '192x192' && i.purpose === 'any')).toBe(true);
    expect(png.some((i) => i.sizes === '512x512' && i.purpose === 'any')).toBe(true);
    expect(png.some((i) => i.sizes === '512x512' && i.purpose === 'maskable')).toBe(true);
  });

  it.each(manifest.icons.filter((i) => i.type === 'image/png'))('$src exists at its declared size', (icon) => {
    const file = readFileSync(new URL(icon.src.replace(/^\//, ''), STATIC));
    expect(pngSize(file).join('x')).toBe(icon.sizes);
  });

  it('every icon file exists', () => {
    for (const icon of manifest.icons) expect(() => readFileSync(new URL(icon.src.replace(/^\//, ''), STATIC))).not.toThrow();
  });
});

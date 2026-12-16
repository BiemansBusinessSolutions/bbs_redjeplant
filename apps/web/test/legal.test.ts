import { describe, expect, it } from 'vitest';
import { mailto, parseLegal } from '../src/lib/legal/legal.ts';

// Placeholder values only: real company details never go in this repo (charter §3.5).
const OK = { available: true, name: 'Voorbeeld B.V.', kvk: '00000000', address: ['Voorbeeldstraat 1'], email: 'info@example.invalid' };

describe('parseLegal', () => {
  it('accepts a valid response', () => {
    expect(parseLegal(OK)).toEqual({ name: 'Voorbeeld B.V.', kvk: '00000000', address: ['Voorbeeldstraat 1'], email: 'info@example.invalid' });
  });

  it('drops unknown keys', () => {
    expect(parseLegal({ ...OK, extra: 'x' })).not.toHaveProperty('extra');
  });

  it('refuses unavailable or malformed responses', () => {
    expect(parseLegal({ available: false })).toBeUndefined();
    expect(parseLegal({ ...OK, name: '' })).toBeUndefined();
    expect(parseLegal({ ...OK, kvk: 1 })).toBeUndefined();
    expect(parseLegal({ ...OK, address: 'Voorbeeldstraat 1' })).toBeUndefined();
    expect(parseLegal(null)).toBeUndefined();
    expect(parseLegal('<html>')).toBeUndefined();
  });
});

describe('mailto', () => {
  it('links plain addresses only', () => {
    expect(mailto('info@example.invalid')).toBe('mailto:info@example.invalid');
    expect(mailto('javascript:alert(1)')).toBeUndefined();
    expect(mailto('a b@example.invalid')).toBeUndefined();
  });
});

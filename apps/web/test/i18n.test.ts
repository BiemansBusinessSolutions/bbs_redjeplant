import { describe, expect, it } from 'vitest';
import { createTranslator, MESSAGES, pickLanguage } from '../src/lib/i18n/core.ts';

describe('i18n', () => {
  it('has the same keys in every language', () => {
    expect(Object.keys(MESSAGES.en).sort()).toEqual(Object.keys(MESSAGES.nl).sort());
  });

  it('includes the shared domain vocabulary', () => {
    expect(MESSAGES.nl['cause.thirsty']).toBe('Je plant heeft waarschijnlijk dorst.');
  });

  it('fills in named parameters', () => {
    const t = createTranslator({ greet: 'Hallo {name}, {name}!' });
    expect(t('greet', { name: 'Fien' })).toBe('Hallo Fien, Fien!');
  });

  it('throws on a missing key, so a typo cannot ship', () => {
    const t = createTranslator({});
    expect(() => t('nope')).toThrow(/nope/);
  });

  it('picks Dutch unless the browser prefers English', () => {
    expect(pickLanguage(['en-GB', 'nl'])).toBe('en');
    expect(pickLanguage(['de-DE'])).toBe('nl');
    expect(pickLanguage(['nl-BE', 'en'])).toBe('nl');
    expect(pickLanguage([])).toBe('nl');
  });
});

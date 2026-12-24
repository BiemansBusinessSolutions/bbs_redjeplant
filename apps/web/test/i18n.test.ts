import { describe, expect, it } from 'vitest';
import { createTranslator, LANGUAGES, MESSAGES, midSentence, pickLanguage } from '../src/lib/i18n/core.ts';

describe('i18n', () => {
  it.each(LANGUAGES)('has the same keys and parameters in %s as in Dutch', (lang) => {
    const params = (text: string) => (text.match(/\{\w+\}/g) ?? []).sort();
    expect(Object.keys(MESSAGES[lang]).sort()).toEqual(Object.keys(MESSAGES.nl).sort());
    for (const [key, text] of Object.entries(MESSAGES[lang])) {
      expect(text.trim(), key).not.toBe('');
      expect(params(text), key).toEqual(params(MESSAGES.nl[key]!));
    }
  });

  it('keeps the capital of a German noun inside a sentence', () => {
    expect(midSentence('Geschnitten', 'de')).toBe('Geschnitten');
    expect(midSentence('Arrosée', 'fr')).toBe('arrosée');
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

  it('picks the first browser language it has, else Dutch', () => {
    expect(pickLanguage(['en-GB', 'nl'])).toBe('en');
    expect(pickLanguage(['de-AT', 'en'])).toBe('de');
    expect(pickLanguage(['fr-BE', 'nl'])).toBe('fr');
    expect(pickLanguage(['es-ES', 'fr'])).toBe('fr');
    expect(pickLanguage(['es-ES'])).toBe('nl');
    expect(pickLanguage(['nl-BE', 'en'])).toBe('nl');
    expect(pickLanguage([])).toBe('nl');
  });
});

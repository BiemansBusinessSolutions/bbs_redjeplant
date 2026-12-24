// Translation core: plain functions, no Svelte, so it is testable in Node.
import domainDe from '../../../../../shared/i18n/domain.de.json' with { type: 'json' };
import domainEn from '../../../../../shared/i18n/domain.en.json' with { type: 'json' };
import domainFr from '../../../../../shared/i18n/domain.fr.json' with { type: 'json' };
import domainNl from '../../../../../shared/i18n/domain.nl.json' with { type: 'json' };
import uiDe from './de.json' with { type: 'json' };
import uiEn from './en.json' with { type: 'json' };
import uiFr from './fr.json' with { type: 'json' };
import uiNl from './nl.json' with { type: 'json' };

export type Language = 'nl' | 'en' | 'fr' | 'de';
export type Messages = Record<string, string>;
export type Translate = (key: string, params?: Record<string, string | number>) => string;

export const LANGUAGES: readonly Language[] = ['nl', 'en', 'fr', 'de'];
export const MESSAGES: Record<Language, Messages> = {
  nl: { ...domainNl, ...uiNl },
  en: { ...domainEn, ...uiEn },
  fr: { ...domainFr, ...uiFr },
  de: { ...domainDe, ...uiDe }
};
/** For dates and numbers. */
export const LOCALES: Record<Language, string> = { nl: 'nl-NL', en: 'en-GB', fr: 'fr-FR', de: 'de-DE' };

export function createTranslator(messages: Messages): Translate {
  return (key, params) => {
    const text = messages[key];
    if (text === undefined) throw new Error(`missing translation: ${key}`);
    return params ? text.replace(/\{(\w+)\}/g, (m, name: string) => String(params[name] ?? m)) : text;
  };
}

/** A label inside a sentence. German nouns keep their capital. */
export function midSentence(label: string, language: Language): string {
  return language === 'de' ? label : label.toLowerCase();
}

/** The first language of the browser that the app has; Dutch when there is none. */
export function pickLanguage(preferred: readonly string[]): Language {
  for (const tag of preferred) {
    const lang = LANGUAGES.find((l) => l === tag.toLowerCase().split('-')[0]);
    if (lang) return lang;
  }
  return 'nl';
}

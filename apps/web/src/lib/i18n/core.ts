// Translation core: plain functions, no Svelte, so it is testable in Node.
import domainEn from '../../../../../shared/i18n/domain.en.json' with { type: 'json' };
import domainNl from '../../../../../shared/i18n/domain.nl.json' with { type: 'json' };
import uiEn from './en.json' with { type: 'json' };
import uiNl from './nl.json' with { type: 'json' };

export type Language = 'nl' | 'en';
export type Messages = Record<string, string>;
export type Translate = (key: string, params?: Record<string, string | number>) => string;

export const LANGUAGES: readonly Language[] = ['nl', 'en'];
export const MESSAGES: Record<Language, Messages> = {
  nl: { ...domainNl, ...uiNl },
  en: { ...domainEn, ...uiEn }
};

export function createTranslator(messages: Messages): Translate {
  return (key, params) => {
    const text = messages[key];
    if (text === undefined) throw new Error(`missing translation: ${key}`);
    return params ? text.replace(/\{(\w+)\}/g, (m, name: string) => String(params[name] ?? m)) : text;
  };
}

/** Dutch first: English only when the browser lists English before Dutch. */
export function pickLanguage(preferred: readonly string[]): Language {
  for (const tag of preferred) {
    const lang = tag.toLowerCase().split('-')[0];
    if (lang === 'nl') return 'nl';
    if (lang === 'en') return 'en';
  }
  return 'nl';
}

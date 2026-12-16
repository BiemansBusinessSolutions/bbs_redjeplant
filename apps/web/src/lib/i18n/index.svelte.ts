// Reactive language state for components. Choice persists in localStorage (a UI preference, not user data).
import { createTranslator, MESSAGES, pickLanguage, type Language, type Translate } from './core.ts';

const KEY = 'rjp.language';

function initial(): Language {
  const saved = typeof localStorage !== 'undefined' ? localStorage.getItem(KEY) : null;
  if (saved === 'nl' || saved === 'en') return saved;
  return pickLanguage(typeof navigator !== 'undefined' ? navigator.languages : []);
}

class I18n {
  language = $state<Language>(initial());
  t: Translate = $derived(createTranslator(MESSAGES[this.language]));

  set(language: Language): void {
    this.language = language;
    localStorage.setItem(KEY, language);
    document.documentElement.lang = language;
  }
}

export const i18n = new I18n();
export type { Language } from './core.ts';
export { LANGUAGES } from './core.ts';

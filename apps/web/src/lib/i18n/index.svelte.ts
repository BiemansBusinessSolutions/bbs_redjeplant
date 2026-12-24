// Reactive language state for components. Choice persists in localStorage (a UI preference, not user data).
import { createTranslator, LANGUAGES, LOCALES, MESSAGES, midSentence, pickLanguage, type Language, type Translate } from './core.ts';

const KEY = 'rjp.language';

function initial(): Language {
  const stored = typeof localStorage !== 'undefined' ? localStorage.getItem(KEY) : null;
  const saved = LANGUAGES.find((l) => l === stored);
  if (saved) return saved;
  return pickLanguage(typeof navigator !== 'undefined' ? navigator.languages : []);
}

class I18n {
  language = $state<Language>(initial());
  t: Translate = $derived(createTranslator(MESSAGES[this.language]));
  /** For dates and numbers. */
  locale = $derived(LOCALES[this.language]);

  /** The label of a key inside a sentence. */
  inSentence(key: string): string {
    return midSentence(this.t(key), this.language);
  }

  set(language: Language): void {
    this.language = language;
    localStorage.setItem(KEY, language);
    document.documentElement.lang = language;
  }
}

export const i18n = new I18n();
export type { Language } from './core.ts';
export { LANGUAGES } from './core.ts';

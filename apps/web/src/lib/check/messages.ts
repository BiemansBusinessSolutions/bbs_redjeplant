// The questions and the advice of the plant check, shared with the native apps.
import de from '../../../../../shared/i18n/checks.de.json' with { type: 'json' };
import en from '../../../../../shared/i18n/checks.en.json' with { type: 'json' };
import fr from '../../../../../shared/i18n/checks.fr.json' with { type: 'json' };
import nl from '../../../../../shared/i18n/checks.nl.json' with { type: 'json' };
import type { Language } from '../i18n/core.ts';

export const CHECK_MESSAGES: Record<Language, Record<string, string>> = { nl, en, fr, de };

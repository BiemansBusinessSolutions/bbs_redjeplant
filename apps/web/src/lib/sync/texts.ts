// What to tell when something the user asked for did not work.
import type { Translate } from '../i18n/core.ts';
import { SyncError } from './api.ts';

export function errorText(t: Translate, e: unknown): string {
  const code = e instanceof SyncError ? e.code : '';
  if (code === 'offline' || code === 'try_tomorrow' || code === 'answered') return t(`sync.error.${code}`);
  if (code === 'subscription_renews') return t('sync.delete_renews');
  if (code === 'subscription_required') return t('sync.replace_needs');
  return t('sync.error.failed');
}

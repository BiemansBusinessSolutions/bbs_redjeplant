// Detects the Google Play app: the same web app, opened by the Android shell in apps/android as a
// Trusted Web Activity (ADR 0013). Chrome only tells the first page load, through its referrer
// (android-app://<package>/), so the answer is kept for the rest of the session. Release 1.1 uses it to
// offer Google Play Billing instead of Stripe; until then it only hides the install nudge.
export const PLAY_PACKAGE = 'nl.redjeplant.app';
const SESSION_KEY = 'rjp.play';

/** True when the referrer is the Play app's package. */
export function isPlayReferrer(referrer: string): boolean {
  return referrer === `android-app://${PLAY_PACKAGE}` || referrer.startsWith(`android-app://${PLAY_PACKAGE}/`);
}

/** Whether this session runs inside the Play app; remembers a first-load match in `storage`. */
export function detectPlayApp(referrer: string, storage: Pick<Storage, 'getItem' | 'setItem'>): boolean {
  try {
    if (isPlayReferrer(referrer)) {
      storage.setItem(SESSION_KEY, '1');
      return true;
    }
    return storage.getItem(SESSION_KEY) === '1';
  } catch {
    // Storage can be unavailable; then only the first page load knows.
    return isPlayReferrer(referrer);
  }
}

export const inPlayApp: boolean = typeof window !== 'undefined' && detectPlayApp(document.referrer, sessionStorage);

import { describe, expect, it } from 'vitest';
import { detectPlayApp, isPlayReferrer } from '../src/lib/pwa/play.ts';

function memoryStorage(): Pick<Storage, 'getItem' | 'setItem'> {
  const m = new Map<string, string>();
  return { getItem: (k) => m.get(k) ?? null, setItem: (k, v) => void m.set(k, v) };
}

describe('Play app detection', () => {
  it('recognises the Play app referrer, with or without a trailing slash', () => {
    expect(isPlayReferrer('android-app://nl.redjeplant.app/')).toBe(true);
    expect(isPlayReferrer('android-app://nl.redjeplant.app')).toBe(true);
  });

  it('ignores other apps, look-alike packages and web referrers', () => {
    expect(isPlayReferrer('android-app://com.android.chrome/')).toBe(false);
    expect(isPlayReferrer('android-app://nl.redjeplant.app.evil/')).toBe(false);
    expect(isPlayReferrer('https://redjeplant.nl/')).toBe(false);
    expect(isPlayReferrer('')).toBe(false);
  });

  it('remembers the Play app for later page loads in the same session', () => {
    const storage = memoryStorage();
    expect(detectPlayApp('', storage)).toBe(false);
    expect(detectPlayApp('android-app://nl.redjeplant.app/', storage)).toBe(true);
    expect(detectPlayApp('https://redjeplant.nl/search', storage)).toBe(true);
  });

  it('still answers for the first load when storage fails', () => {
    const broken = { getItem: () => { throw new Error('denied'); }, setItem: () => { throw new Error('denied'); } };
    expect(detectPlayApp('android-app://nl.redjeplant.app/', broken)).toBe(true);
    expect(detectPlayApp('', broken)).toBe(false);
  });
});

// The install nudge: Chromium's install prompt where it exists, instructions on iOS Safari. Never inside
// the Google Play app, which is already installed.
import { inPlayApp } from './play.ts';

const DISMISSED_KEY = 'rjp.install.dismissed';

interface BeforeInstallPromptEvent extends Event {
  prompt(): Promise<void>;
  userChoice: Promise<{ outcome: 'accepted' | 'dismissed' }>;
}

class InstallState {
  #prompt = $state.raw<BeforeInstallPromptEvent | undefined>(undefined);
  dismissed = $state(false);
  standalone = $state(false);
  ios = $state(false);

  constructor() {
    if (typeof window === 'undefined') return;
    this.dismissed = localStorage.getItem(DISMISSED_KEY) === '1';
    this.standalone =
      inPlayApp ||
      window.matchMedia('(display-mode: standalone)').matches ||
      (navigator as { standalone?: boolean }).standalone === true;
    // iPadOS reports itself as a Mac; touch points tell them apart.
    this.ios = /iPhone|iPad|iPod/.test(navigator.userAgent) || (navigator.userAgent.includes('Macintosh') && navigator.maxTouchPoints > 1);
    window.addEventListener('beforeinstallprompt', (e) => {
      e.preventDefault();
      this.#prompt = e as BeforeInstallPromptEvent;
    });
    window.addEventListener('appinstalled', () => (this.#prompt = undefined));
  }

  /** What to offer: the browser's install prompt, iOS instructions, or nothing. */
  get offer(): 'prompt' | 'ios' | undefined {
    if (this.dismissed || this.standalone) return undefined;
    if (this.#prompt) return 'prompt';
    return this.ios ? 'ios' : undefined;
  }

  async install(): Promise<void> {
    const p = this.#prompt;
    if (!p) return;
    await p.prompt();
    await p.userChoice;
    this.#prompt = undefined;
  }

  dismiss(): void {
    this.dismissed = true;
    localStorage.setItem(DISMISSED_KEY, '1');
  }
}

export const installState = new InstallState();

const PERSIST_ASKED_KEY = 'rjp.persist.asked';

/**
 * Asks the browser to keep our storage, once per device (Firefox shows a prompt for it, so a
 * refusal is not asked again on every added plant).
 */
export async function requestPersistence(): Promise<boolean> {
  try {
    if (!navigator.storage?.persist) return false;
    if (await navigator.storage.persisted()) return true;
    if (localStorage.getItem(PERSIST_ASKED_KEY) === '1') return false;
    localStorage.setItem(PERSIST_ASKED_KEY, '1');
    return await navigator.storage.persist();
  } catch {
    return false;
  }
}

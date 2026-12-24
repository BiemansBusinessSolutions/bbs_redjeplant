// Loads the legal details once per page load; the last good copy is kept for offline use.
import { parseLegal, type LegalDetails } from './legal.ts';

const CACHE_KEY = 'rjp.legal';

class LegalState {
  details = $state.raw<LegalDetails | undefined>(undefined);
  #started = false;

  load(): void {
    if (this.#started || typeof window === 'undefined') return;
    this.#started = true;
    try {
      this.details = parseLegal(JSON.parse(localStorage.getItem(CACHE_KEY) ?? 'null'));
    } catch {
      // Ignore a broken cached copy.
    }
    fetch('/v1/legal', { headers: { Accept: 'application/json' } })
      .then(async (res) => {
        if (res.status === 503) {
          // Not configured: show nothing rather than an outdated copy.
          localStorage.removeItem(CACHE_KEY);
          this.details = undefined;
          return;
        }
        if (!res.ok) return;
        const body: unknown = await res.json();
        const details = parseLegal(body);
        if (!details) return;
        this.details = details;
        localStorage.setItem(CACHE_KEY, JSON.stringify({ available: true, ...details }));
      })
      .catch(() => {
        // Offline (or the dev server, which has no PHP): keep the cached copy, if any.
      });
  }
}

export const legal = new LegalState();

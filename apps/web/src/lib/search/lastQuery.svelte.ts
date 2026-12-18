// The last search query of this browser session. Leaving the search screen (a species, another tab, a reload)
// must not throw the query away: a wrong tap should cost one Back, not a retyped search.
// Kept in sessionStorage so it survives full page loads but starts empty in a new session.
const KEY = 'rjp.search.lastQuery';

function read(): string {
  try {
    return sessionStorage.getItem(KEY) ?? '';
  } catch {
    return '';
  }
}

class LastQuery {
  value = $state(typeof sessionStorage === 'undefined' ? '' : read());

  set(q: string): void {
    this.value = q;
    try {
      if (q) sessionStorage.setItem(KEY, q);
      else sessionStorage.removeItem(KEY);
    } catch {
      // Storage can be unavailable (private mode, quota); the in-memory value still works.
    }
  }

  /** The search screen's URL for the last query. */
  get href(): string {
    const q = this.value.trim();
    return q ? `/search?q=${encodeURIComponent(q)}` : '/search';
  }
}

export const lastQuery = new LastQuery();

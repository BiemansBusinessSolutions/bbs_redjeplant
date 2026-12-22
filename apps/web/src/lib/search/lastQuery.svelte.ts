// The last search (words and filters) of this browser session. Leaving the search screen (a species, another tab,
// a reload) must not throw it away: a wrong tap should cost one Back, not a retyped search.
// Kept in sessionStorage so it survives full page loads but starts empty in a new session.
import type { SpeciesFilter } from '../plantdb/query.ts';
import { parseFilters, searchHref } from './url.ts';

const KEY = 'rjp.search.lastQuery';
const FILTERS_KEY = 'rjp.search.lastFilters';

function read(key: string): string {
  if (typeof sessionStorage === 'undefined') return '';
  try {
    return sessionStorage.getItem(key) ?? '';
  } catch {
    return '';
  }
}

function write(key: string, value: string): void {
  try {
    if (value) sessionStorage.setItem(key, value);
    else sessionStorage.removeItem(key);
  } catch {
    // Storage can be unavailable (private mode, quota); the in-memory value still works.
  }
}

class LastQuery {
  value = $state(read(KEY));
  filters = $state.raw<SpeciesFilter[]>(parseFilters(read(FILTERS_KEY)));

  set(q: string, filters: SpeciesFilter[]): void {
    this.value = q;
    this.filters = filters;
    write(KEY, q);
    write(FILTERS_KEY, filters.join(','));
  }

  /** The search screen's URL for the last search. */
  get href(): string {
    return searchHref(this.value.trim(), this.filters);
  }
}

export const lastQuery = new LastQuery();

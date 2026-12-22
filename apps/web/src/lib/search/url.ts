// The search screen's URL: ?q=<words>&f=<filter>,<filter>
import { SPECIES_FILTERS, type SpeciesFilter } from '../plantdb/query.ts';

/** Known filters in a comma-separated list, in their fixed order; anything else is ignored. */
export function parseFilters(value: string | null): SpeciesFilter[] {
  const given = new Set(value?.split(','));
  return SPECIES_FILTERS.filter((f) => given.has(f));
}

export function searchHref(q: string, filters: readonly SpeciesFilter[] = []): string {
  const params = [q && `q=${encodeURIComponent(q)}`, filters.length > 0 && `f=${filters.join(',')}`].filter(Boolean);
  return params.length ? `/search?${params.join('&')}` : '/search';
}

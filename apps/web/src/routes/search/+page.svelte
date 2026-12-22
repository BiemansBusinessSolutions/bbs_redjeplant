<script lang="ts">
  import { onMount } from 'svelte';
  import { replaceState } from '$app/navigation';
  import { page } from '$app/state';
  import { Check, Search } from '@lucide/svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { browseSpecies, searchSpecies, SPECIES_FILTERS, type SpeciesFilter } from '#lib/plantdb/query.ts';
  import PlantLabel from '#lib/plants/PlantLabel.svelte';
  import { lastQuery } from '#lib/search/lastQuery.svelte.ts';
  import { parseFilters, searchHref } from '#lib/search/url.ts';

  // The URL wins (Back, shared links); otherwise pick up the last query of this session.
  const params = page.url.searchParams;
  const fromUrl = params.has('q') || params.has('f');
  const initial = fromUrl ? (params.get('q') ?? '') : lastQuery.value;
  let query = $state(initial);
  let debounced = $state(initial);
  let filters = $state.raw<SpeciesFilter[]>(fromUrl ? parseFilters(params.get('f')) : lastQuery.filters);

  // On a phone the row scrolls sideways: a filter set by the link that led here must be in view.
  let filterRow = $state<HTMLElement>();
  onMount(() => {
    const active = filterRow?.querySelector<HTMLElement>('[aria-pressed="true"]');
    if (filterRow && active) filterRow.scrollLeft = active.offsetLeft - filterRow.offsetLeft - 16;
  });

  function toggle(filter: SpeciesFilter): void {
    filters = SPECIES_FILTERS.filter((f) => (f === filter) !== filters.includes(f));
  }

  $effect(() => {
    void plantDb.load().catch(() => {});
  });

  $effect(() => {
    const q = query;
    const f = filters;
    // Remember at once, not debounced: a result tapped right after typing must still find its way back.
    lastQuery.set(q, f);
    const timer = setTimeout(() => {
      debounced = q;
      // Keep the search in the URL (shallow), so Back from a species page restores the results.
      const url = new URL(searchHref(q, f), page.url.href);
      if (url.href !== page.url.href) replaceState(url, {});
    }, 150);
    return () => clearTimeout(timer);
  });

  // Without words the whole guide is there to browse.
  const results = $derived(
    !plantDb.db ? []
    : debounced.trim() ? searchSpecies(plantDb.db, debounced, i18n.language, filters)
    : browseSpecies(plantDb.db, filters, i18n.language)
  );
</script>

<svelte:head><title>{i18n.t('search.title')} · {i18n.t('app.name')}</title></svelte:head>

<h1>{i18n.t('search.title')}</h1>

<label class="field">
  <span class="sr-only">{i18n.t('search.label')}</span>
  <Search size={24} aria-hidden="true" />
  <input type="search" bind:value={query} placeholder={i18n.t('search.placeholder')} autocomplete="off"
    spellcheck="false" enterkeyhint="search" />
</label>

<div class="filters" bind:this={filterRow} role="group" aria-label={i18n.t('filter.title')}>
  {#each SPECIES_FILTERS as f (f)}
    <button type="button" aria-pressed={filters.includes(f)} onclick={() => toggle(f)}>
      {#if filters.includes(f)}<Check size={18} aria-hidden="true" />{/if}{i18n.t(`filter.${f}`)}
    </button>
  {/each}
</div>

{#if plantDb.error && !plantDb.db}
  <p class="card" role="alert">{i18n.t('search.error')}</p>
{:else if !plantDb.db}
  <p class="muted" aria-live="polite">{i18n.t('search.loading')}</p>
{:else}
  <p class="status" aria-live="polite">
    {#if results.length > 0}{results.length === 1 ? i18n.t('search.count_one') : i18n.t('search.count', { count: results.length })}
    {:else if debounced.trim()}{i18n.t('search.none', { query: debounced.trim() })}
    {:else}{i18n.t('search.none_filtered')}{/if}
    {#if filters.length > 0}<button type="button" onclick={() => (filters = [])}>{i18n.t('filter.clear')}</button>{/if}
  </p>
  <ul class="results">
    {#each results as hit (hit.id)}
      <li><PlantLabel {hit} /></li>
    {/each}
  </ul>
{/if}

{#if plantDb.stale}<p class="muted small">{i18n.t('species.stale')}</p>{/if}

<style>
  .field {
    display: flex; align-items: center; gap: 12px; max-width: 680px; padding: 0 16px; margin-bottom: 14px;
    background: var(--surface); border: 2px solid var(--text); border-radius: var(--rjp-radius-sm);
  }
  .field:focus-within { outline: 3px solid var(--primary); outline-offset: 2px; }
  input { flex: 1; min-width: 0; min-height: 56px; border: 0; background: transparent; color: var(--text); font: inherit; font-size: 1.15rem; }
  input::placeholder { color: var(--muted); opacity: 1; }
  input:focus { outline: none; }
  /* One row that scrolls sideways on a phone, so the results stay in view. */
  .filters { display: flex; gap: 8px; margin: 0 calc(-1 * var(--gutter)); padding: 4px var(--gutter); overflow-x: auto; scrollbar-width: none; }
  .filters button {
    flex: none; display: inline-flex; align-items: center; gap: 6px; min-height: var(--tap); padding: 0 14px; border: 2px solid var(--control); border-radius: var(--rjp-radius-sm);
    background: transparent; color: var(--text); font: inherit; font-size: 0.97rem; font-weight: 600; cursor: pointer; white-space: nowrap;
  }
  .filters button:hover { border-color: var(--text); }
  .filters button[aria-pressed='true'] { background: var(--field); border-color: var(--field); color: var(--on-field); }
  @media (min-width: 760px) { .filters { flex-wrap: wrap; } }
  .status { display: flex; align-items: center; gap: 16px; min-height: var(--tap); margin: 10px 0; color: var(--muted); }
  .status button { min-height: var(--tap); padding: 0; border: 0; background: none; color: var(--primary); font: inherit; text-decoration: underline; text-underline-offset: 0.18em; cursor: pointer; }
  .results { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: repeat(auto-fill, minmax(max(150px, 18%), 1fr)); gap: 12px; }
  @media (min-width: 760px) { .results { gap: 20px; } }
</style>

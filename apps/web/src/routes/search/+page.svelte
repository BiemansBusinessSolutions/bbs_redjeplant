<script lang="ts">
  import { replaceState } from '$app/navigation';
  import { page } from '$app/state';
  import { ChevronRight, Search } from '@lucide/svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { searchSpecies } from '#lib/plantdb/query.ts';
  import SpeciesThumb from '#lib/plants/SpeciesThumb.svelte';
  import { lastQuery } from '#lib/search/lastQuery.svelte.ts';

  // The URL wins (Back, shared links); otherwise pick up the last query of this session.
  const initial = page.url.searchParams.get('q') ?? lastQuery.value;
  let query = $state(initial);
  let debounced = $state(initial);

  $effect(() => {
    void plantDb.load().catch(() => {});
  });

  $effect(() => {
    const q = query;
    // Remember at once, not debounced: a result tapped right after typing must still find its way back.
    lastQuery.set(q);
    const timer = setTimeout(() => {
      debounced = q;
      // Keep the query in the URL (shallow), so Back from a species page restores the results.
      const url = new URL(page.url.href);
      if (q) url.searchParams.set('q', q);
      else url.searchParams.delete('q');
      if (url.href !== page.url.href) replaceState(url, {});
    }, 150);
    return () => clearTimeout(timer);
  });

  const results = $derived(plantDb.db ? searchSpecies(plantDb.db, debounced, i18n.language) : []);
</script>

<svelte:head><title>{i18n.t('search.title')} · {i18n.t('app.name')}</title></svelte:head>

<h1>{i18n.t('search.title')}</h1>

<label class="field">
  <span class="sr-only">{i18n.t('search.label')}</span>
  <Search size={20} aria-hidden="true" />
  <input type="search" bind:value={query} placeholder={i18n.t('search.placeholder')} autocomplete="off"
    spellcheck="false" enterkeyhint="search" />
</label>

{#if plantDb.error && !plantDb.db}
  <p class="card" role="alert">{i18n.t('search.error')}</p>
{:else if !plantDb.db}
  <p class="muted" aria-live="polite">{i18n.t('search.loading')}</p>
{:else if !debounced.trim()}
  <p class="muted">{i18n.t('search.hint')}</p>
{:else if results.length === 0}
  <p class="muted" aria-live="polite">{i18n.t('search.none', { query: debounced.trim() })}</p>
{:else}
  <ul class="results">
    {#each results as hit (hit.id)}
      <li>
        <a href="/species/{hit.id}">
          <SpeciesThumb src={hit.thumb} size={72} />
          <span class="text">
            <strong>{hit.primaryName}</strong>
            <em>{hit.scientificName}</em>
            {#if hit.matchedName !== hit.primaryName && hit.matchedName !== hit.scientificName}
              <span class="muted">{i18n.t('search.also_known', { name: hit.matchedName })}</span>
            {/if}
          </span>
          <ChevronRight size={20} aria-hidden="true" />
        </a>
      </li>
    {/each}
  </ul>
{/if}

{#if plantDb.stale}<p class="muted small">{i18n.t('species.stale')}</p>{/if}

<style>
  .field {
    display: flex; align-items: center; gap: var(--rjp-spacing-sm); padding: 0 var(--rjp-spacing-md);
    background: var(--surface); border: 2px solid var(--line); border-radius: var(--rjp-radius-lg);
    color: var(--muted); margin-bottom: var(--rjp-spacing-md);
  }
  .field:focus-within { border-color: var(--primary); }
  input { flex: 1; min-height: 52px; border: 0; background: transparent; color: var(--text); font: inherit; font-size: 1.1rem; }
  input:focus { outline: none; }
  .results { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--rjp-spacing-sm); }
  .results a {
    display: flex; align-items: center; gap: var(--rjp-spacing-md); min-height: 64px; padding: var(--rjp-spacing-sm);
    background: var(--surface); border: 1px solid var(--line); border-radius: var(--rjp-radius-md);
    color: var(--text); text-decoration: none;
  }
  .text { flex: 1; display: grid; }
  em { color: var(--muted); font-size: 0.95rem; }
  .small { font-size: 0.85rem; }
</style>

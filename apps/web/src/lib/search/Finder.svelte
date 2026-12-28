<script lang="ts">
  // The plant guide. Type a name and the plant is drawn next to it; below stand all plants, on shelves.
  // It is both the guide and the start screen.
  import { goto, replaceState } from '$app/navigation';
  import { page } from '$app/state';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import Plant from '#lib/draw/Plant.svelte';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { browseSpecies, searchSpecies, SPECIES_FILTERS, type SpeciesFilter } from '#lib/plantdb/query.ts';
  import ActionIcon, { type ActionIconName } from '#lib/ui/ActionIcon.svelte';
  import IconButton from '#lib/ui/IconButton.svelte';
  import { frontRowFirst, TRIOS } from '#lib/search/frontRow.ts';
  import { mascot } from '#lib/ui/mascot.svelte.ts';
  import { lastQuery } from '#lib/search/lastQuery.svelte.ts';
  import { parseFilters, searchHref } from '#lib/search/url.ts';

  /** `restore`: without a search in the URL, pick up the last one of this session (the guide, not the start screen). */
  let { restore = false }: { restore?: boolean } = $props();

  const t = $derived(i18n.t);

  // The URL wins (Back, shared links). Read once: afterwards this screen writes the URL.
  const path = page.url.pathname;
  // Back to this screen: page.url misses what was written with replaceState, the address bar does not.
  const params = page.url.search || location.pathname !== path ? page.url.searchParams : new URLSearchParams(location.search);
  const fromUrl = params.has('q') || params.has('f');
  const start = () => (!fromUrl && restore ? { q: lastQuery.value, f: lastQuery.filters } : { q: params.get('q') ?? '', f: parseFilters(params.get('f')) });
  let query = $state(start().q);
  let debounced = $state(start().q);
  let filters = $state.raw<SpeciesFilter[]>(start().f);

  const ICONS: Record<SpeciesFilter, ActionIconName> = { indoor: 'indoor', outdoor: 'outdoor', dry: 'dry', petsafe: 'petsafe', easy: 'easy' };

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
      const url = new URL(searchHref(q, f).replace('/search', path), page.url.href);
      if (url.href !== page.url.href) replaceState(url, {});
    }, 120);
    return () => clearTimeout(timer);
  });

  const words = $derived(debounced.trim());
  const results = $derived(
    !plantDb.db ? []
    : words ? searchSpecies(plantDb.db, words, i18n.language, filters)
    : frontRowFirst(browseSpecies(plantDb.db, filters, i18n.language))
  );
  const best = $derived(words ? results[0] : undefined);
  const trio = $derived.by(() => {
    const all = plantDb.db ? browseSpecies(plantDb.db, [], i18n.language) : [];
    return TRIOS[new Date().getDate() % TRIOS.length]!.map((scientificName) => {
      const hit = all.find((h) => h.scientificName === scientificName);
      return { scientificName, id: hit?.id, primaryName: hit?.primaryName };
    });
  });
  /** The rest of the best match's name, shown behind what was typed. */
  const rest = $derived.by(() => {
    const name = best?.matchedName ?? '';
    return query && query.length < 20 && name.toLowerCase().startsWith(query.toLowerCase()) ? name.slice(query.length) : '';
  });

  function submit(event: SubmitEvent): void {
    event.preventDefault();
    // Not from the debounced results: Enter can come right after the last letter.
    const hit = query.trim() && plantDb.db ? searchSpecies(plantDb.db, query, i18n.language, filters)[0] : undefined;
    if (hit) void goto(`/species/${hit.id}`);
  }
</script>

<section class="stage bleed">
  <form class="ask" onsubmit={submit} role="search">
    <div class="hello">
      <!-- The mascot itself is in the header (Brand.svelte), and stands here until people scroll. -->
      <span class="mascot" {@attach mascot.standsHere}></span>
      <h1><label for="finder">{t('finder.title')}</label></h1>
    </div>
    <div class="field">
      <input id="finder" type="search" bind:value={query} placeholder={t('finder.placeholder')} autocomplete="off"
        autocapitalize="off" spellcheck="false" enterkeyhint="search" />
      {#if rest}<span class="rest" aria-hidden="true"><i>{query}</i>{rest}</span>{/if}
    </div>
    {#if words}
      <ul class="names">
        {#each results.slice(0, 4) as hit (hit.id)}
          <li><a href="/species/{hit.id}">{hit.primaryName}{#if hit.matchedName !== hit.primaryName}<span>{hit.matchedName === hit.scientificName ? hit.scientificName : t('search.also_known', { name: hit.matchedName })}</span>{/if}</a></li>
        {/each}
      </ul>
    {/if}
  </form>
  <div class="drawn">
    {#if best}
      {#key best.id}<a href="/species/{best.id}" tabindex="-1" aria-hidden="true"><Plant species={best.scientificName} grow /></a>{/key}
    {:else if !words}
      <!-- Plants to press before you have typed anything. They are there at once; the links follow with the guide. -->
      {#each trio as plant, i (plant.scientificName)}
        <a class="t{i}" href={plant.id && `/species/${plant.id}`}><Plant species={plant.scientificName} grow /><span>{plant.primaryName ?? ''}</span></a>
      {/each}
    {/if}
  </div>
</section>

<section class="guide" aria-labelledby="browse">
  <div class="head">
  <div class="filters" role="group" aria-label={t('filter.title')}>
    {#each SPECIES_FILTERS as f (f)}
      <button type="button" aria-pressed={filters.includes(f)} aria-label={t(`filter.${f}`)} title={t(`filter.${f}`)} onclick={() => toggle(f)}
        ><ActionIcon name={ICONS[f]} />{#if f === 'easy'}<span>{t('filter.easy')}</span>{/if}</button>
    {/each}
    {#if plantDb.db && results.length === 0 && filters.length > 0}
      <IconButton look="quiet" icon="close" label={t('filter.clear')} onclick={() => (filters = [])} />
    {/if}
  </div>
  <h2 id="browse" class={{ 'sr-only': !words && !filters.length && !plantDb.error }} aria-live="polite">
    {#if (plantDb.error && !plantDb.db) || (!words && !filters.length)}{t('search.title')}
    {:else if !plantDb.db}{t('search.loading')}
    {:else if results.length > 0}{results.length === 1 ? t('search.count_one') : t('search.count', { count: results.length })}
    {:else if !filters.length}{t('search.none', { query: words })}
    {:else}{t('search.none_filtered')}{/if}
    <!-- What the pressed icons mean. -->
    {#if filters.length}<span>{filters.map((f) => t(`filter.${f}`)).join(', ')}</span>{/if}
  </h2>
  </div>
  {#if plantDb.error && !plantDb.db}
    <p role="alert">{t('search.error')}</p>
  {:else}
    <ul class="shelves">
      {#each results as hit, i (hit.id)}
        <li>
          <a href="/species/{hit.id}">
            <Plant species={hit.scientificName} lazy={i > 11} />
            <span class="caption"><strong>{hit.primaryName}</strong>
              <em>{hit.scientificName}</em></span>
          </a>
        </li>
      {/each}
    </ul>
  {/if}
  {#if plantDb.stale}<p class="small">{t('species.stale')}</p>{/if}
</section>

<style>
  .hello { display: grid; grid-template-columns: auto minmax(0, 1fr); align-items: center; gap: clamp(12px, 2vw, 24px); margin-bottom: clamp(18px, 3vw, 32px); }
  .mascot { width: clamp(104px, 31vw, 150px); aspect-ratio: 50 / 56; }
  .stage { position: relative; display: grid; grid-template-columns: minmax(0, 1fr); margin-top: calc(-1 * var(--main-top)); overflow: clip; background: linear-gradient(to top, var(--floor) var(--floor-h), transparent 0); --floor-h: 110px; }
  h1 { margin: 0; font-size: clamp(2.3rem, 1rem + 7vw, 4.6rem); }
  .ask { position: relative; z-index: 1; padding-top: 12px; }
  .field { position: relative; border-radius: var(--rjp-radius-lg); background: var(--surface); }
  input, .rest { padding: 0 24px; font: inherit; font-weight: 600; font-size: clamp(1.4rem, 1.2rem + 0.8vw, 1.8rem); letter-spacing: -0.01em; line-height: 72px; white-space: pre; }
  input {
    display: block; width: 100%; height: 72px; margin: 0; border: 0; border-radius: inherit; background: none; appearance: none; color: var(--text); caret-color: var(--brand);
  }
  input::placeholder { color: var(--muted); opacity: 0.8; }
  input::-webkit-search-cancel-button { appearance: none; }
  .rest { position: absolute; inset: 0; overflow: hidden; pointer-events: none; color: var(--muted); }
  .rest i { visibility: hidden; font-style: normal; }
  .names { list-style: none; margin: 10px 0 0; padding: 0; }
  .names a { display: block; min-height: var(--tap); padding: 7px 24px; border-radius: var(--rjp-radius-sm); color: var(--text); font-size: 1.2rem; font-weight: 600; text-decoration: none; }
  .names a:hover { background: var(--floor); }
  .names span { display: block; color: var(--muted); font-size: 1rem; font-weight: 400; }

  .drawn { display: flex; align-items: flex-end; justify-content: center; min-height: 250px; margin-top: 14px; }
  .drawn a { position: relative; width: 200px; padding-bottom: 14px; color: var(--text); text-align: center; text-decoration: none; }
  .drawn :is(.t0, .t1, .t2) { flex: 1 1 0; min-width: 0; }
  .drawn .t1 { z-index: 1; }
  .drawn :is(.t0, .t1, .t2) :global(svg) { width: 130%; margin-inline: -15%; }
  .drawn :is(.t0, .t1, .t2) span { font-size: 0.8rem; }
  .drawn span { display: block; min-height: 1.3em; margin-top: 8px; hyphens: auto; overflow-wrap: anywhere; font-size: 0.98rem; font-weight: 700; letter-spacing: -0.02em; line-height: 1.3; }
  .drawn a:hover span { text-decoration: underline; text-underline-offset: 3px; }
  .drawn :global(svg) { transform-origin: 50% 100%; transition: transform 240ms cubic-bezier(0.2, 1.3, 0.4, 1); }
  .drawn a:hover :global(svg) { transform: scale(1.04); }

  .guide { padding-top: 28px; }
  h2 { margin: 0; font-size: 1.5rem; }
  h2 span { display: block; margin-top: 4px; color: var(--muted); font-size: 1rem; font-weight: 500; letter-spacing: 0; line-height: 1.3; }
  .head { display: flex; flex-wrap: wrap; align-items: center; gap: 14px 24px; margin-bottom: 8px; }
  .filters { display: flex; gap: 6px; }
  .filters > button {
    display: inline-flex; align-items: center; justify-content: center; gap: 8px; min-width: 48px; min-height: 48px; padding: 0; border: 2px solid var(--text); border-radius: var(--rjp-radius-md); background: none; color: var(--text); font: inherit; font-weight: 600; cursor: pointer;
  }
  .filters > button:has(span) { padding: 0 14px 0 10px; }
  .filters > button:hover { background: var(--floor); }
  .filters > button[aria-pressed='true'] { background: var(--text); color: var(--bg); }
  @media (max-width: 388px) { .filters button span { display: none; } .filters > button:has(span) { padding: 0; } }

  /* No gaps between the plants, so the shelf runs on along the row. */
  .shelves { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: repeat(auto-fill, minmax(max(150px, 19%), 1fr)); }
  .shelves li { display: flex; min-width: 0; }
  .shelves a { flex: 1; min-width: 0; display: flex; flex-direction: column; padding-top: 22px; color: var(--text); text-decoration: none; }
  /* In front of the shelf, so that the feet hang over it. */
  .shelves :global(svg) { position: relative; z-index: 1; width: 80%; margin: 0 auto; transform-origin: 50% 100%; transition: transform 240ms cubic-bezier(0.2, 1.3, 0.4, 1); }
  .shelves a:hover :global(svg) { transform: scale(1.05); }
  .caption { flex: 1; padding: 9px 8px 14px; border-top: 6px solid var(--text); text-align: center; line-height: 1.2; }
  .caption strong { display: block; font-size: 1.1rem; font-weight: 700; letter-spacing: -0.02em; overflow-wrap: break-word; hyphens: auto; }
  .caption em { color: var(--muted); font-size: 0.86rem; font-style: normal; }
  .shelves a:hover strong { text-decoration: underline; text-underline-offset: 3px; }

  @media (min-width: 860px) {
    /* Low enough that the first shelf of the guide shows below it. */
    .stage { grid-template-columns: minmax(0, 5fr) minmax(0, 6.4fr); min-height: clamp(460px, 100svh - 300px, 640px); align-items: end; }
    .mascot { width: 176px; }
    .ask { align-self: center; padding: 0 0 60px; }
    .names span { display: inline-block; margin-left: 10px; }
    .drawn { margin-left: 40px; }
    .drawn a { width: min(78%, 340px, 100svh * 0.46); padding-bottom: 20px; }
    .drawn .t1 { flex-grow: 1.35; }
    .drawn .t1 :global(svg) { width: 100%; margin: 0; }
    .drawn :is(.t0, .t2) :global(svg) { width: 118%; margin-inline: -9%; }
    .drawn span, .drawn :is(.t0, .t1, .t2) span { font-size: 1.05rem; }
  }
</style>

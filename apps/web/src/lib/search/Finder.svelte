<script lang="ts">
  // The plant guide as a nursery bench: every plant stands as a label in the soil, from full sun down to shade.
  // Typing a name leaves only the plants that match. It is both the guide and the start screen.
  import { flip } from 'svelte/animate';
  import { replaceState } from '$app/navigation';
  import { page } from '$app/state';
  import { ArrowLeft, ArrowRight } from '@lucide/svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { browseSpecies, searchSpecies, SPECIES_FILTERS, type CareProfile, type SpeciesFilter } from '#lib/plantdb/query.ts';
  import PlantLabel from '#lib/plants/PlantLabel.svelte';
  import { benchView } from '#lib/search/benchView.svelte.ts';
  import { frontRowFirst } from '#lib/search/frontRow.ts';
  import { lastQuery } from '#lib/search/lastQuery.svelte.ts';
  import { parseFilters, searchHref } from '#lib/search/url.ts';

  /** `restore`: without a search in the URL, pick up the last one of this session (the guide, not the start screen). */
  let { restore = false }: { restore?: boolean } = $props();

  const LIGHT: CareProfile['light'][] = ['full_sun', 'bright_indirect', 'partial_shade', 'shade'];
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

  function toggle(filter: SpeciesFilter): void {
    benchView.reset();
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
    }, 150);
    return () => clearTimeout(timer);
  });

  const words = $derived(debounced.trim());
  const results = $derived(
    !plantDb.db ? []
    : words ? searchSpecies(plantDb.db, words, i18n.language, filters)
    : frontRowFirst(browseSpecies(plantDb.db, filters, i18n.language))
  );
  const benches = $derived.by(() => {
    const filled = LIGHT.map((light) => ({ light, hits: results.filter((h) => h.care?.light === light) })).filter((b) => b.hits.length > 0);
    // With a search, the bench with the best match comes first.
    return words ? filled.sort((a, b) => results.indexOf(a.hits[0]!) - results.indexOf(b.hits[0]!)) : filled;
  });

  /** How far a label sticks out of the soil: uneven, as planted by hand, but the same on every visit. */
  const depth = (id: string) => 34 + (parseInt(id.slice(0, 4), 16) % 5) * 13;

  function slide(event: MouseEvent, direction: 1 | -1): void {
    const row = (event.currentTarget as HTMLElement).closest('section')?.querySelector('ul');
    const smooth = !matchMedia('(prefers-reduced-motion: reduce)').matches;
    row?.scrollBy({ left: direction * row.clientWidth * 0.8, behavior: smooth ? 'smooth' : 'auto' });
  }
  const still = typeof matchMedia !== 'undefined' && matchMedia('(prefers-reduced-motion: reduce)').matches;
</script>

<div class="ask bleed on-field">
  <h1><label for="finder">{t('finder.title')}</label></h1>
  <input id="finder" type="search" bind:value={query} placeholder={t('finder.placeholder')} autocomplete="off"
    autocapitalize="off" spellcheck="false" enterkeyhint="search" />
  {#if !restore}<p class="explain">{t('finder.explain')}</p>{/if}
  <div class="filters" role="group" aria-label={t('filter.title')}>
    {#each SPECIES_FILTERS as f (f)}
      <button type="button" aria-pressed={filters.includes(f)} onclick={() => toggle(f)}>{t(`filter.${f}`)}</button>
    {/each}
  </div>
</div>

{#if plantDb.error && !plantDb.db}
  <p class="message" role="alert">{t('search.error')}</p>
{:else if !plantDb.db}
  <!-- The empty benches are there from the start, so the labels arrive in place and nothing jumps. -->
  <p class="sr-only" aria-live="polite">{t('search.loading')}</p>
  {#each LIGHT as light (light)}
    <div class="bench light-{light}" aria-hidden="true">
      <div class="head"><p class="name">{t(`light.${light}`)}</p></div>
      <div class="empty"></div>
    </div>
  {/each}
{:else}
  <p class={results.length ? 'sr-only' : 'message'} aria-live="polite">
    {#if results.length > 0}{results.length === 1 ? t('search.count_one') : t('search.count', { count: results.length })}
    {:else if words && !filters.length}{t('search.none', { query: words })}
    {:else}{t('search.none_filtered')}{/if}
  </p>
  {#if results.length === 0 && filters.length > 0}
    <button type="button" class="button" onclick={() => { benchView.reset(); filters = []; }}>{t('filter.clear')}</button>
  {/if}
  {#each benches as bench, b (bench.light)}
    {const unfolded = $derived(benchView.unfolded.includes(bench.light))}
    <section class={['bench', `light-${bench.light}`, { wrap: !!words || unfolded }]} aria-labelledby="bench-{bench.light}">
      <header class="head">
        <h2 class="name" id="bench-{bench.light}">{t(`light.${bench.light}`)} <span>{bench.hits.length}</span></h2>
        {#if !words && bench.hits.length > 6}
          <button type="button" class="all" aria-expanded={unfolded} aria-describedby="bench-{bench.light}" onclick={() => benchView.toggle(bench.light)}>
            {t(unfolded ? 'finder.show_row' : 'finder.show_all')}
          </button>
        {/if}
        {#if !words && !unfolded}
          <div class="arrows">
            <button type="button" onclick={(e) => slide(e, -1)} aria-label={t('finder.earlier')}><ArrowLeft size={26} aria-hidden="true" /></button>
            <button type="button" onclick={(e) => slide(e, 1)} aria-label={t('finder.later')}><ArrowRight size={26} aria-hidden="true" /></button>
          </div>
        {/if}
      </header>
      <ul {@attach benchView.remember(bench.light)}>
        {#each bench.hits as hit, i (hit.id)}
          <li style:--depth="{depth(hit.id)}px" style:--i={Math.min(i, 9)} animate:flip={{ duration: still ? 0 : 260 }}>
            <PlantLabel {hit} eager={b === 0 && i < 8} />
          </li>
        {/each}
      </ul>
    </section>
  {/each}
{/if}

{#if plantDb.stale}<p class="message small">{t('species.stale')}</p>{/if}

<style>
  .ask { margin-top: calc(-1 * var(--main-top)); padding-block: 8px 20px; background: var(--field); color: var(--on-field); }
  h1 { margin: 0; font-size: clamp(2.5rem, 1.4rem + 5vw, 5.6rem); line-height: 0.95; }
  input {
    display: block; width: 100%; margin: 0; padding: 0 0 0.06em; border: 0; border-bottom: 4px solid var(--brand); border-radius: 0; background: none; appearance: none;
    color: var(--brand); caret-color: var(--brand); font-family: var(--display); font-weight: 800; font-size: clamp(3.4rem, 1.6rem + 9vw, 9rem); line-height: 1;
  }
  input::placeholder { color: color-mix(in srgb, var(--on-field) 48%, var(--field)); opacity: 1; }
  input::-webkit-search-cancel-button { appearance: none; }
  input:focus { outline: none; border-bottom-color: var(--on-field); }
  .explain { margin: 14px 0 0; font-size: 1.12rem; }
  .filters { display: flex; flex-wrap: wrap; gap: 0 26px; margin-top: 10px; }
  .filters button {
    min-height: var(--tap); padding: 0; border: 0; background: none; color: var(--on-field); font: inherit; font-size: 1.06rem; cursor: pointer;
    text-decoration: underline; text-decoration-color: color-mix(in srgb, var(--on-field) 40%, transparent); text-underline-offset: 6px;
  }
  .filters button:hover { text-decoration-color: var(--brand); }
  .filters button[aria-pressed='true'] { color: var(--brand); font-weight: 800; text-decoration-color: var(--brand); text-decoration-thickness: 3px; }

  .message { margin: 40px 0 20px; font-size: 1.2rem; }

  .bench { --edge: max(var(--gutter), calc(50vw - var(--page) / 2)); margin-inline: calc(50% - 50vw); padding-top: 22px; }
  .head { display: flex; align-items: center; gap: 20px; min-height: 48px; padding: 0 var(--edge); }
  .name { flex: 1; margin: 0; font-family: var(--display); font-weight: 800; font-size: clamp(2rem, 1.5rem + 2vw, 3.2rem); line-height: 1; }
  .name span { font-weight: 400; }
  .all {
    min-height: var(--tap); padding: 0; border: 0; background: none; color: inherit; font: inherit; font-size: 1.06rem; white-space: nowrap; cursor: pointer;
    text-decoration: underline; text-decoration-color: color-mix(in srgb, currentColor 45%, transparent); text-underline-offset: 6px;
  }
  .all:hover { text-decoration-color: currentColor; }
  .empty { height: 402px; border-bottom: 26px solid var(--soil); }
  .arrows { display: none; }
  @media (hover: hover) and (min-width: 760px) { .arrows { display: flex; gap: 6px; } }
  .arrows button { display: grid; place-items: center; width: 48px; height: 48px; border: 0; background: none; color: inherit; cursor: pointer; }
  .arrows button:hover { translate: 0 -2px; }
  .bench:last-child { margin-bottom: -48px; }
  .bench :focus-visible { outline-color: var(--on-ground); }

  ul {
    list-style: none; margin: 0; padding: 14px var(--edge) 0; display: flex; align-items: flex-end; gap: 14px; overflow: auto hidden;
    scroll-padding-inline: var(--edge); scrollbar-width: none; border-bottom: 26px solid var(--soil);
  }
  /* As many columns as fit, and at least two on the narrowest phone. */
  .wrap ul { display: grid; grid-template-columns: repeat(auto-fill, minmax(min(150px, 50% - 7px), 1fr)); overflow: hidden; row-gap: 0; }
  /* Every plant stands on its own stake; the row's soil hides the end of it. */
  li { --stick: calc(var(--depth) * 0.62); position: relative; flex: none; width: 156px; padding-bottom: var(--stick); animation: rise 380ms cubic-bezier(0.2, 0.9, 0.3, 1) backwards; animation-delay: calc(var(--i) * 28ms); }
  li::before { content: ''; position: absolute; left: 50%; bottom: -14px; width: 30px; height: calc(var(--stick) + 14px); margin-left: -15px; background: var(--stake); clip-path: polygon(0 0, 100% 0, 66% 100%, 34% 100%); }
  /* When the matches wrap, each line gets its own soil. */
  .wrap li::before { bottom: 0; height: var(--stick); }
  .wrap li::after { content: ''; position: absolute; left: -100vw; right: -100vw; bottom: 0; height: 18px; background: var(--soil); }
  .wrap li { width: auto; padding-top: 14px; }
  .wrap ul { border-bottom-width: 0; padding-bottom: 0; }
  @keyframes rise { from { transform: translateY(100%); } }
  @media (min-width: 760px) { .empty { height: 448px; } li { --stick: var(--depth); width: 188px; } ul { gap: 20px; } .wrap ul { grid-template-columns: repeat(auto-fill, minmax(188px, 1fr)); } .wrap li { width: auto; } }
</style>

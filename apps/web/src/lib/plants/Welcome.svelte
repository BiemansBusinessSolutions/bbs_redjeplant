<script lang="ts">
  // The start screen of someone without plants: what this is, a search field, and ways into the plant guide.
  import { goto } from '$app/navigation';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { browseSpecies, SPECIES_FILTERS } from '#lib/plantdb/query.ts';
  import PlantLabel from '#lib/plants/PlantLabel.svelte';
  import { searchHref } from '#lib/search/url.ts';

  // Well-known plants with a clear photo: snake plant, Chinese money plant, lavender.
  const EXAMPLES = ['Dracaena trifasciata', 'Pilea peperomioides', 'Lavandula angustifolia'];

  const t = $derived(i18n.t);
  let query = $state('');

  $effect(() => {
    void plantDb.load().catch(() => {});
  });

  const all = $derived(plantDb.db ? browseSpecies(plantDb.db, [], i18n.language) : []);
  const examples = $derived(EXAMPLES.flatMap((name) => all.find((s) => s.scientificName === name) ?? []));
  const routes = $derived(SPECIES_FILTERS.map((f) => ({
    filter: f,
    count: plantDb.db ? browseSpecies(plantDb.db, [f], i18n.language).length : undefined
  })));

  function search(event: SubmitEvent): void {
    event.preventDefault();
    void goto(searchHref(query.trim()));
  }
</script>

<section class="hero on-field">
  <div class="inner">
    <div class="intro">
      <h1>{t('home.title')}</h1>
      <p class="lead">{t('home.lead')}</p>
      <form action="/search" role="search" onsubmit={search}>
        <label for="home-search">{t('search.label')}</label>
        <div class="field">
          <input id="home-search" name="q" type="search" bind:value={query} placeholder={t('search.placeholder')} autocomplete="off"
            spellcheck="false" enterkeyhint="search" />
          <button class="button brand" type="submit">{t('home.search_action')}</button>
        </div>
      </form>
      <p class="free">{t('home.free')}</p>
    </div>
    <ul class="labels" aria-label={t('home.examples')}>
      {#each examples as hit (hit.id)}
        <li><PlantLabel {hit} eager /></li>
      {/each}
    </ul>
  </div>
  <div class="soil"></div>
</section>

<section class="browse" aria-labelledby="browse">
  <h2 id="browse">{t('home.browse.title')}</h2>
  <ul>
    {#each routes as r (r.filter)}
      <li><a href={searchHref('', [r.filter])}><span>{t(`filter.${r.filter}`)}</span><span class="count">{r.count ?? ''}</span></a></li>
    {/each}
  </ul>
  <p><a href="/search">{t('home.browse.all')}</a></p>
</section>

<section class="more">
  <div>
    <h2>{t('home.keep.title')}</h2>
    <p>{t('home.keep.body')}</p>
  </div>
  <div>
    <h2>{t('home.offline.title')}</h2>
    <p>{t('home.offline.body')}</p>
  </div>
</section>

<style>
  /* Full-bleed, straight under the header (which has the same colour). */
  .hero { margin: calc(-1 * var(--main-top)) calc(50% - 50vw) 0; background: var(--field); color: var(--on-field); overflow: clip; }
  .inner { max-width: calc(var(--page) + 2 * var(--gutter)); margin: 0 auto; padding: 28px var(--gutter) 0; }
  h1 { font-size: clamp(4.6rem, 2.2rem + 11vw, 10rem); line-height: 0.88; margin: 0 0 20px; }
  .lead { max-width: 25em; margin: 0 0 28px; font-size: 1.2rem; line-height: 1.45; }
  label { display: block; margin-bottom: 6px; font-weight: 700; }
  .field { display: flex; gap: 8px; max-width: 520px; }
  input {
    flex: 1; min-width: 0; min-height: 56px; padding: 0 16px; border: 2px solid var(--on-field); border-radius: var(--rjp-radius-sm);
    background: var(--on-field); color: #12241a; font: inherit; font-size: 1.1rem;
  }
  input::placeholder { color: #566a5d; opacity: 1; }
  input:focus-visible { outline-offset: 2px; }
  .button { min-height: 56px; }
  .free { margin: 12px 0 0; color: var(--on-field-muted); }

  /* The labels stand in the soil: their stakes run down behind it. */
  .labels { list-style: none; display: grid; grid-template-columns: repeat(3, 44vw); justify-content: center; gap: 12px; margin: 36px 0 0; padding: 0; min-height: calc(44vw + 170px); align-items: end; }
  .labels li { position: relative; padding-bottom: 46px; transform-origin: 50% 100%; animation: plant 520ms cubic-bezier(0.2, 0.9, 0.3, 1) backwards; }
  .labels li::after { content: ''; position: absolute; z-index: -1; left: 50%; bottom: -30px; width: 34px; height: 80px; margin-left: -17px; background: var(--stake); clip-path: polygon(0 0, 100% 0, 62% 100%, 38% 100%); }
  .labels li:nth-child(1) { rotate: -3deg; }
  .labels li:nth-child(2) { translate: 0 -22px; rotate: 1.5deg; animation-delay: 90ms; }
  .labels li:nth-child(2)::after { height: 104px; bottom: -54px; }
  .labels li:nth-child(3) { rotate: 4deg; animation-delay: 180ms; }
  .labels { isolation: isolate; }
  @keyframes plant { from { transform: translateY(-70px); opacity: 0; } }
  .soil { position: relative; height: 34px; background: var(--soil); }

  @media (min-width: 900px) {
    .inner { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 600px); gap: 48px; align-items: end; padding-top: 48px; }
    .intro { align-self: center; padding-bottom: 72px; }
    h1 { font-size: clamp(6.6rem, 11vw, 9.6rem); margin-bottom: 36px; }
    .labels { grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 16px; margin: 0; min-height: 440px; }
    .labels li { padding-bottom: 76px; }
    .labels li::after { bottom: -10px; height: 92px; }
    .labels li:nth-child(2) { translate: 0 -54px; }
    .labels li:nth-child(2)::after { height: 146px; bottom: -64px; }
  }

  .browse { padding: 64px 0 8px; }
  .browse h2, .more h2 { font-size: clamp(2rem, 1.6rem + 1.6vw, 2.8rem); }
  .browse ul { list-style: none; margin: 0; padding: 0; display: grid; column-gap: 48px; border-top: 2px solid var(--text); }
  .browse li a {
    display: flex; align-items: baseline; justify-content: space-between; gap: 16px; padding: 14px 0 12px; border-bottom: 1px solid var(--line);
    color: var(--text); text-decoration: none; font-family: var(--display); font-weight: 700; font-size: 1.8rem; line-height: 1.05;
  }
  .browse li a:hover span:first-child { text-decoration: underline; text-decoration-color: var(--brand); text-decoration-thickness: 4px; text-underline-offset: 5px; }
  .count { color: var(--muted); font-weight: 500; }
  @media (min-width: 700px) { .browse ul { grid-template-columns: 1fr 1fr; } }

  .more { display: grid; gap: 32px 48px; padding: 48px 0 0; }
  .more p { max-width: 34em; margin: 0; }
  .more h2 { margin-bottom: 8px; font-size: 1.9rem; }
  @media (min-width: 700px) { .more { grid-template-columns: 1fr 1fr; } }
</style>

<script lang="ts">
  import { requestPersistence } from '#lib/pwa/install.svelte.ts';
  import { afterNavigate, goto } from '$app/navigation';
  import { page } from '$app/state';
  import { ArrowLeft, Droplets, Flower2, Info, Plus, Repeat, Sun, Thermometer, TriangleAlert, Wind } from '@lucide/svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { getSpecies } from '#lib/plantdb/query.ts';
  import SpeciesPhoto from '#lib/plants/SpeciesPhoto.svelte';
  import UserDbNotice from '#lib/plants/UserDbNotice.svelte';
  import { lastQuery } from '#lib/search/lastQuery.svelte.ts';
  import { userDb } from '#lib/userdb/index.svelte.ts';

  $effect(() => {
    void plantDb.load().catch(() => {});
  });

  const species = $derived(plantDb.db ? getSpecies(plantDb.db, page.params.id ?? '', i18n.language) : undefined);
  const t = $derived(i18n.t);
  const otherNames = $derived(species
    ? [...species.names[i18n.language], ...species.names[i18n.language === 'nl' ? 'en' : 'nl'], ...species.names.la]
        .filter((n, i, all) => n !== species.primaryName && n !== species.scientificName && all.indexOf(n) === i)
    : []);
  const reportUrl = $derived(species
    ? `https://github.com/BiemansBusinessSolutions/bbs_redjeplant/issues/new?template=plant_data_correction.yml&scientific_name=${encodeURIComponent(species.scientificName)}`
    : '');

  // Came here from the search results: "back" is a real history Back, so the results and their scroll
  // position come back exactly as they were. Otherwise (deep link, from a plant) go to the last search.
  let fromSearch = $state(false);
  afterNavigate(({ from }) => {
    fromSearch = from?.route.id === '/search';
  });
  function back(event: MouseEvent): void {
    if (!fromSearch || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    history.back();
  }

  let adding = $state(false);
  let addFailed = $state(false);
  async function addToMyPlants(speciesId: string): Promise<void> {
    adding = true;
    addFailed = false;
    try {
      const id = await userDb.call('addPlant', { speciesId });
      // Ask the browser to keep our data now that there is something worth keeping.
      void requestPersistence();
      await goto(`/plants/${id}`, { state: { added: true } });
    } catch {
      addFailed = true;
    } finally {
      adding = false;
    }
  }
</script>

<svelte:head><title>{species?.primaryName ?? t('search.title')} · {t('app.name')}</title></svelte:head>

<a class="back" href={lastQuery.href} onclick={back}><ArrowLeft size={20} aria-hidden="true" />{t('species.back')}</a>

{#if plantDb.error && !plantDb.db}
  <p class="card" role="alert">{t('search.error')}</p>
{:else if !plantDb.db}
  <p class="muted">{t('search.loading')}</p>
{:else if !species}
  <p class="card">{t('species.not_found')}</p>
{:else}
  <header>
    {#if species.image}<SpeciesPhoto image={species.image} name={species.primaryName} />{/if}
    <h1>{species.primaryName}</h1>
    <p class="latin"><em>{species.scientificName}</em></p>
    {#if species.care}
      <p class="tags">
        <span class="tag">{t(`category.${species.care.category}`)}</span>
        <span class="tag">{t(`difficulty.${species.care.difficulty}`)}</span>
      </p>
    {/if}
    {#if userDb.status === 'ready'}
      <button class="button add" type="button" disabled={adding} onclick={() => addToMyPlants(species.id)}>
        <Plus size={20} aria-hidden="true" />{t('plants.add')}
      </button>
      {#if addFailed}<p role="alert">{t('plants.action_failed')}</p>{/if}
    {:else if userDb.status !== 'loading' && userDb.status !== 'idle'}
      <UserDbNotice />
    {/if}
  </header>

  {#if species.care}
    {@const c = species.care}
    <section aria-labelledby="safety">
      <h2 id="safety">{t('species.safety')}</h2>
      <div class="grid two">
        {#each [['pets', c.toxicity_pets], ['children', c.toxicity_children]] as [who, level] (who)}
          <div class="card tox {level}">
            {#if level !== 'none'}<TriangleAlert size={22} aria-hidden="true" />{/if}
            <div><span class="label">{t(`species.${who}`)}</span><strong>{t(`toxicity.${level}`)}</strong></div>
          </div>
        {/each}
      </div>
    </section>

    <section aria-labelledby="care">
      <h2 id="care">{t('species.care')}</h2>
      <div class="grid">
        <div class="card row"><Droplets aria-hidden="true" /><div><span class="label">{t('species.water')}</span>
          <strong>{t(`water_need.${c.water_need}`)}</strong><span>{t(`soil_moisture.${c.soil_moisture}`)}</span></div></div>
        <div class="card row"><Sun aria-hidden="true" /><div><span class="label">{t('species.light')}</span>
          <strong>{t(`light.${c.light}`)}</strong></div></div>
        <div class="card row"><Thermometer aria-hidden="true" /><div><span class="label">{t('species.temperature')}</span>
          <strong>{t('species.temp_range', { min: c.temp_min_c ?? '?', max: c.temp_max_c ?? '?' })}</strong>
          <span>{t(`hardiness.${c.hardiness}`)}</span></div></div>
        <div class="card row"><Wind aria-hidden="true" /><div><span class="label">{t('species.humidity')}</span>
          <strong>{t(`humidity.${c.humidity}`)}</strong></div></div>
        <div class="card row"><Repeat aria-hidden="true" /><div><span class="label">{t('species.repot')}</span>
          <strong>{c.repot_interval_months >= 120 ? t('species.repot_rarely') : t('species.repot_every', { months: c.repot_interval_months })}</strong></div></div>
        <div class="card row"><Flower2 aria-hidden="true" /><div><span class="label">{t('species.feed')}</span>
          <strong>{c.fertilize_weeks ? t('species.feed_every', { weeks: c.fertilize_weeks }) : t('species.feed_none')}</strong></div></div>
      </div>
    </section>
  {/if}

  <section aria-labelledby="about">
    <h2 id="about">{t('species.about')}</h2>
    {#if otherNames.length}<p><span class="label">{t('species.names')}</span> {otherNames.join(', ')}</p>{/if}
    {#if species.family}<p class="muted">{t('species.family', { family: species.family })}</p>{/if}
    {#if species.care}<p class="muted">{t(`confidence.${species.care.confidence}`)}</p>{/if}
    <p class="card note"><Info size={20} aria-hidden="true" /><span>{t('species.disclosure')}</span></p>
    <p><a href={reportUrl} target="_blank" rel="noopener noreferrer">{t('species.report')}</a></p>
    <details>
      <summary>{t('species.sources')}</summary>
      <ul>
        {#each species.sources as s (s.source)}
          <li>{#if s.url}<a href={s.url} target="_blank" rel="noopener noreferrer">{s.source}</a>{:else}{s.source}{/if}
            · {s.licence} · {s.retrievedOn}</li>
        {/each}
      </ul>
    </details>
  </section>
{/if}

<style>
  .back { display: inline-flex; align-items: center; gap: var(--rjp-spacing-xs); min-height: var(--tap); text-decoration: none; }
  h1 { margin-bottom: 0; }
  .latin { margin: 0 0 var(--rjp-spacing-sm); color: var(--muted); }
  .add { margin-top: var(--rjp-spacing-md); }
  .tags { display: flex; flex-wrap: wrap; gap: var(--rjp-spacing-sm); margin: 0; }
  .tag { padding: 2px 10px; border-radius: 999px; background: color-mix(in srgb, var(--primary) 14%, transparent); font-size: 0.9rem; }
  .grid { display: grid; gap: var(--rjp-spacing-sm); }
  @media (min-width: 560px) { .grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
  .grid.two { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .grid > * { min-width: 0; }
  .row, .tox { display: flex; gap: var(--rjp-spacing-md); align-items: flex-start; }
  .row :global(svg) { color: var(--primary); flex: none; margin-top: 2px; }
  .row div, .tox div { display: grid; }
  .label { color: var(--muted); font-size: 0.85rem; }
  .tox.toxic, .tox.mild, .tox.unknown { border-color: var(--warning); }
  .tox.toxic :global(svg), .tox.mild :global(svg), .tox.unknown :global(svg) { color: var(--warning); flex: none; }
  .tox.toxic strong { color: var(--warning); }
  .note { display: flex; gap: var(--rjp-spacing-sm); font-size: 0.95rem; }
  .note :global(svg) { flex: none; color: var(--primary); }
  details { margin-top: var(--rjp-spacing-md); }
  summary { min-height: var(--tap); display: flex; align-items: center; cursor: pointer; }
</style>

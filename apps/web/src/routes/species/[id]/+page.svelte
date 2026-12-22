<script lang="ts">
  import { requestPersistence } from '#lib/pwa/install.svelte.ts';
  import { afterNavigate, goto } from '$app/navigation';
  import { page } from '$app/state';
  import { ArrowLeft } from '@lucide/svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { getSpecies } from '#lib/plantdb/query.ts';
  import SpeciesPhoto from '#lib/plants/SpeciesPhoto.svelte';
  import Pictogram from '#lib/ui/Pictogram.svelte';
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
    fromSearch = from?.route.id === '/search' || from?.route.id === '/';
  });
  function back(event: MouseEvent): void {
    if (!fromSearch || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    history.back();
  }

  function repotText(months: number): string {
    if (months >= 120) return t('species.repot_rarely');
    if (months === 12) return t('species.repot_every_year');
    return months % 12 === 0 ? t('species.repot_every_years', { years: months / 12 }) : t('species.repot_every', { months });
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

{#if !species}
  <a class="back" href={lastQuery.href} onclick={back}><ArrowLeft size={20} aria-hidden="true" />{t('species.back')}</a>
{/if}

{#if plantDb.error && !plantDb.db}
  <p class="card" role="alert">{t('search.error')}</p>
{:else if !plantDb.db}
  <p class="muted">{t('search.loading')}</p>
{:else if !species}
  <p class="card">{t('species.not_found')}</p>
{:else}
  <div class="sign bleed light-{species.care?.light ?? 'none'}">
    <a class="back" href={lastQuery.href} onclick={back}><ArrowLeft size={20} aria-hidden="true" />{t('species.back')}</a>
    <h1>{species.primaryName}</h1>
    <div class={['cols', { nophoto: !species.image }]}>
      <div class="needs">
        <p class="latin"><em>{species.scientificName}</em>{#if species.care}, {t(`category.${species.care.category}`).toLowerCase()}{/if}</p>
        {#if species.care}
          {const c = $derived(species.care)}
          <ul>
            <li><span class="icon"><Pictogram kind="water" level={c.water_need} size={30} /></span>
              <div><strong>{t(`water_need.${c.water_need}`)}</strong>{t(`soil_moisture.${c.soil_moisture}`)}</div></li>
            <li><span class="icon"><Pictogram kind="light" level={c.light} size={40} /></span>
              <div><strong>{t(`light.${c.light}`)}</strong></div></li>
            {#each [['pets', c.toxicity_pets], ['children', c.toxicity_children]] as const as [who, level] (who)}
              <li><span class="icon"><Pictogram kind={who} {level} size={38} /></span>
                <div><strong>{t(`species.toxic_to_${who}.${level}`)}</strong></div></li>
            {/each}
          </ul>
        {/if}
        {#if userDb.status === 'ready'}
          <button class="button big" type="button" disabled={adding} onclick={() => addToMyPlants(species.id)}>{t('plants.add')}</button>
          {#if addFailed}<p role="alert">{t('plants.action_failed')}</p>{/if}
        {:else if userDb.status !== 'loading' && userDb.status !== 'idle'}
          <UserDbNotice />
        {/if}
      </div>
      {#if species.image}<div class="photo"><SpeciesPhoto image={species.image} name={species.primaryName} /></div>{/if}
    </div>
  </div>

  <div class="rest">
      {#if species.care}
        {const c = $derived(species.care)}
        <section aria-labelledby="care">
          <h2 id="care">{t('species.care')}</h2>
          <dl class="rows">
            <div><dt>{t('species.temperature')}</dt><dd>{t('species.temp_range', { min: c.temp_min_c ?? '?', max: c.temp_max_c ?? '?' })}</dd></div>
            <div><dt>{t('species.hardiness')}</dt><dd>{t(`hardiness.${c.hardiness}`)}</dd></div>
            <div><dt>{t('species.humidity')}</dt><dd>{t(`humidity.${c.humidity}`)}</dd></div>
            <div><dt>{t('species.feed')}</dt><dd>{c.fertilize_weeks ? t('species.feed_every', { weeks: c.fertilize_weeks }) : t('species.feed_none')}</dd></div>
            <div><dt>{t('species.repot')}</dt><dd>{repotText(c.repot_interval_months)}</dd></div>
          </dl>
        </section>
      {/if}

      <section aria-labelledby="about">
        <h2 id="about">{t('species.about')}</h2>
        <dl class="rows">
          {#if otherNames.length}<div><dt>{t('species.names')}</dt><dd>{otherNames.join(', ')}</dd></div>{/if}
          {#if species.family}<div><dt>{t('species.family_label')}</dt><dd>{species.family}</dd></div>{/if}
        </dl>
        <p>{#if species.care}{t(`confidence.${species.care.confidence}`)}.{' '}{/if}{t('species.disclosure')}</p>
        <p><a href={reportUrl} target="_blank" rel="noopener noreferrer">{t('species.report')}</a></p>
        <details>
          <summary>{t('species.sources')}</summary>
          <ul>
            {#each species.sources as s (s.source)}
              <li>{#if s.url}<a href={s.url} target="_blank" rel="noopener noreferrer">{s.source}</a>{:else}{s.source}{/if}, {s.licence}, {s.retrievedOn}</li>
            {/each}
          </ul>
        </details>
      </section>
  </div>
{/if}

<style>
  .rest { display: grid; gap: 0 64px; }
  section { margin-top: 40px; }
  .rows { margin: 0; }
  .rows > div { display: grid; grid-template-columns: 8.5rem 1fr; gap: 16px; padding: 10px 0; border-bottom: 1px solid var(--line); }
  .rows dt { color: var(--muted); }
  .rows dd { margin: 0; overflow-wrap: anywhere; }
  summary { padding: 9px 0; cursor: pointer; }

  @media (min-width: 860px) { .rest { grid-template-columns: 1fr 1fr; } }
</style>

<script lang="ts">
  import { requestPersistence } from '#lib/pwa/install.svelte.ts';
  import { afterNavigate, goto } from '$app/navigation';
  import { page } from '$app/state';
  import { ArrowLeft, Plus } from '@lucide/svelte';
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
    fromSearch = from?.route.id === '/search';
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

<a class="back" href={lastQuery.href} onclick={back}><ArrowLeft size={20} aria-hidden="true" />{t('species.back')}</a>

{#if plantDb.error && !plantDb.db}
  <p class="card" role="alert">{t('search.error')}</p>
{:else if !plantDb.db}
  <p class="muted">{t('search.loading')}</p>
{:else if !species}
  <p class="card">{t('species.not_found')}</p>
{:else}
  <article>
    <div class="photo">
      {#if species.image}<SpeciesPhoto image={species.image} name={species.primaryName} />{/if}
    </div>

    <div class="info">
      <h1>{species.primaryName}</h1>
      <p class="latin"><em>{species.scientificName}</em></p>

      {#if species.care}
        {@const c = species.care}
        <p class="kind">{t(`category.${c.category}`)}, {t(`difficulty.${c.difficulty}`).toLowerCase()}</p>
        <dl class="glance">
          <div><dt>{t('species.water')}</dt><dd><Pictogram kind="water" level={c.water_need} size={34} />
            <strong>{t(`water_need.${c.water_need}`)}</strong><span>{t(`soil_moisture.${c.soil_moisture}`)}</span></dd></div>
          <div><dt>{t('species.light')}</dt><dd><Pictogram kind="light" level={c.light} size={34} />
            <strong>{t(`light.${c.light}`)}</strong></dd></div>
          {#each [['pets', c.toxicity_pets], ['children', c.toxicity_children]] as const as [who, level] (who)}
            <div class="tox {level}"><dt>{t(`species.${who}`)}</dt><dd><Pictogram kind={who} {level} size={34} />
              <strong>{t(`toxicity.${level}`)}</strong></dd></div>
          {/each}
        </dl>
      {/if}

      {#if userDb.status === 'ready'}
        <button class="button add" type="button" disabled={adding} onclick={() => addToMyPlants(species.id)}>
          <Plus size={22} aria-hidden="true" />{t('plants.add')}
        </button>
        {#if addFailed}<p role="alert">{t('plants.action_failed')}</p>{/if}
      {:else if userDb.status !== 'loading' && userDb.status !== 'idle'}
        <UserDbNotice />
      {/if}

      {#if species.care}
        {@const c = species.care}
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
  </article>
{/if}

<style>
  article { display: grid; gap: 24px 56px; margin-top: 8px; }
  .info { min-width: 0; }
  h1 { margin-bottom: 6px; }
  .latin { margin: 0; color: var(--muted); font-size: 1.15rem; }
  .kind { margin: 2px 0 0; color: var(--muted); }

  /* The answers people come for, as on the back of a label. */
  .glance { display: grid; grid-template-columns: 1fr 1fr; gap: 2px; margin: 20px 0; border-radius: var(--rjp-radius-sm); overflow: hidden; }
  .glance > div { padding: 14px 16px 16px; background: var(--surface); }
  .glance dt { color: var(--muted); font-size: 0.94rem; }
  .glance dd { display: grid; gap: 2px; margin: 6px 0 0; color: var(--primary); }
  .glance strong { margin-top: 8px; font-family: var(--display); font-weight: 800; font-size: 1.5rem; line-height: 1; color: var(--text); }
  .glance span { margin-top: 3px; color: var(--text); font-size: 0.94rem; line-height: 1.35; }
  .tox.mild dd, .tox.toxic dd, .tox.toxic strong, .tox.mild strong { color: var(--warning); }
  .tox.unknown dd { color: var(--muted); }

  .add { width: 100%; min-height: 56px; font-size: 1.06rem; }
  section { margin-top: 40px; }
  .rows { margin: 0; border-top: 2px solid var(--text); }
  .rows > div { display: grid; grid-template-columns: 8.5rem 1fr; gap: 16px; padding: 11px 0; border-bottom: 1px solid var(--line); }
  .rows dt { color: var(--muted); }
  .rows dd { margin: 0; overflow-wrap: anywhere; }
  summary { padding: 9px 0; cursor: pointer; }

  @media (min-width: 860px) {
    article { grid-template-columns: minmax(0, 5fr) minmax(0, 6fr); }
    .photo { position: sticky; top: 24px; align-self: start; }
    .add { width: auto; }
  }
</style>

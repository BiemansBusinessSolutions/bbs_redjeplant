<script lang="ts">
  import { requestPersistence } from '#lib/pwa/install.svelte.ts';
  import { afterNavigate, goto } from '$app/navigation';
  import { page } from '$app/state';
  import { ArrowLeft } from '@lucide/svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { getSpecies } from '#lib/plantdb/query.ts';
  import SpeciesPhoto from '#lib/plants/SpeciesPhoto.svelte';
  import Plant from '#lib/draw/Plant.svelte';
  import FactIcon from '#lib/plants/FactIcon.svelte';
  import { plantSpots, type Spot } from '#lib/draw/plant.ts';
  import { recipeFor } from '#lib/draw/species.ts';
  import { suggestInterval } from '#lib/pwa/reminders.ts';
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

  // The three things to know point at the drawing: light at a leaf, toxicity at another, water at the pot.
  // `y` is where the text starts, in the drawing's units; the line runs from there to the spot.
  const clamp = (v: number, min: number, max: number) => Math.min(max, Math.max(min, v));
  const spots = $derived(species ? plantSpots(recipeFor(species.scientificName)) : undefined);
  const wide = $derived(spots && {
    light: { y: clamp(spots.leafLeft.y, 70, 270), to: spots.leafLeft },
    toxic: { y: clamp(spots.leafRight.y, 40, 205), to: spots.leafRight },
    water: { y: spots.potRight.y, to: spots.potRight }
  });
  const narrow = $derived(spots && {
    light: { y: 24, to: spots.leafLeft }, toxic: { y: 118, to: spots.lowLeft }, water: { y: 308, to: spots.potLeft }
  });
  const c = $derived(species?.care);
  const waterDays = $derived(suggestInterval('water', species?.care));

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

{#snippet lines(kind: string, all: [number, { y: number; to: Spot }][])}
  <svg class="lines {kind}" viewBox="0 0 300 400" aria-hidden="true">
    {#each all as [x, line], i (i)}
      <path d="M{x} {line.y}L{line.to.x} {line.to.y}" vector-effect="non-scaling-stroke" />
      <circle cx={line.to.x} cy={line.to.y} r="4.5" />
    {/each}
  </svg>
{/snippet}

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
  <div class="plantstage bleed">
    <a class="back" href={lastQuery.href} onclick={back}><ArrowLeft size={20} aria-hidden="true" />{t('species.back')}</a>
    <h1 class={{ long: species.primaryName.length > 22 }}>{species.primaryName}</h1>
    <p class="latin">{species.scientificName}{#if species.care}, {t(`category.${species.care.category}`).toLowerCase()}{/if}</p>
    <div class="diagram">
      <div class="drawing">
        {#key species.id}<Plant species={species.scientificName} grow />{/key}
        {#if c && wide && narrow}
          {@render lines('wide', [[0, wide.light], [300, wide.toxic], [300, wide.water]])}
          {@render lines('narrow', [[22, narrow.light], [22, narrow.toxic], [22, narrow.water]])}
        {/if}
      </div>
      {#if c && wide && narrow}
        <div class="note left" style:--y={wide.light.y} style:--ny={narrow.light.y}>
          <strong><FactIcon name={`light.${c.light}`} />{t(`light.${c.light}`)}</strong>
        </div>
        <div class="note right" style:--y={wide.toxic.y} style:--ny={narrow.toxic.y}>
          <strong>
            <span class="sr-only">{t(`species.toxic_to_pets.${c.toxicity_pets}`)}. {t(`species.toxic_to_children.${c.toxicity_children}`)}.</span>
            <span class="toxicity" aria-hidden="true">
              {#if c.toxicity_pets === c.toxicity_children}
                <span><FactIcon name={`pets.${c.toxicity_pets}`} /><FactIcon name={`people.${c.toxicity_children}`} />
                  {t(c.toxicity_pets === 'unknown' ? 'toxicity.both_unknown' : `toxicity.${c.toxicity_pets}`)}</span>
              {:else}
                <span><FactIcon name={`pets.${c.toxicity_pets}`} />{t(`toxicity.${c.toxicity_pets}`)}</span>
                <span><FactIcon name={`people.${c.toxicity_children}`} />{t(`toxicity.${c.toxicity_children}`)}</span>
              {/if}
            </span>
          </strong>
        </div>
        <div class="note right" style:--y={wide.water.y} style:--ny={narrow.water.y}>
          <strong><FactIcon name={`water.${c.water_need}`} />{t('species.water_every', { days: waterDays ?? 7 })}</strong>
          <p>{t(`soil_moisture.${c.soil_moisture}`)}</p>
        </div>
      {/if}
    </div>
    <div class="have">
      {#if userDb.status === 'ready'}
        <button class="button big" type="button" disabled={adding} onclick={() => addToMyPlants(species.id)}>{t('plants.add')}</button>
        {#if addFailed}<p role="alert">{t('plants.action_failed')}</p>{/if}
      {:else if userDb.status !== 'loading' && userDb.status !== 'idle'}
        <UserDbNotice />
      {/if}
    </div>
  </div>

  <div class="rest">
      {#if species.image}
        <section aria-labelledby="photo">
          <h2 id="photo">{t('species.photo')}</h2>
          <SpeciesPhoto image={species.image} name={species.primaryName} />
        </section>
      {/if}
      <div>
      {#if c}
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
        {#if c}<p>{t(`confidence.${c.confidence}`)}.</p>{/if}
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
  </div>
{/if}

<style>
  .diagram { position: relative; margin-top: 18px; --fact-icon: 28px; }
  /* Phones: the texts on the left, the drawing on the right. From 860px: texts on both sides. */
  .drawing { position: relative; width: 62%; margin: 0 -6% 0 auto; }
  .lines { position: absolute; inset: 0; width: 100%; height: 100%; overflow: visible; stroke: var(--text); stroke-width: 2; fill: var(--text); }
  .lines path { fill: none; }
  .lines.wide { display: none; }
  .note { position: absolute; left: 0; top: calc(var(--ny) / 4 * 1% - var(--fact-icon) / 2); width: 46%; line-height: 1.25; }
  .note strong, .toxicity span { display: flex; align-items: center; gap: 7px; }
  .note strong { min-height: var(--fact-icon); font-size: 1.14rem; font-weight: 800; letter-spacing: -0.03em; line-height: 1; }
  .toxicity { display: flex; flex-wrap: wrap; gap: 6px 18px; }
  .toxicity :global(svg + svg) { margin-left: -3px; }
  .note p { margin: 5px 0 0; font-size: 0.96rem; }
  @media (max-width: 379px) {
    .diagram { --fact-icon: 25px; }
    .note strong { font-size: 1.02rem; }
    .note p { margin-top: 3px; font-size: 0.86rem; }
  }
  .have { position: relative; padding: 22px 0 26px; }
  .have .button { width: 100%; }
  .have p { margin: 8px 0 0; }

  .rest { display: grid; gap: 0 64px; }
  section { margin-top: 40px; }
  .rows { margin: 0; }
  .rows > div { display: grid; grid-template-columns: 8.5rem 1fr; gap: 16px; padding: 10px 0; border-bottom: 1px solid var(--line); }
  .rows dt { color: var(--muted); }
  .rows dd { margin: 0; overflow-wrap: anywhere; }
  summary { padding: 9px 0; cursor: pointer; }

  @media (min-width: 860px) {
    .rest { grid-template-columns: 1fr 1fr; }
    .diagram { margin-top: -20px; --fact-icon: 42px; }
    .drawing { width: min(420px, 62svh); margin: 0 auto; }
    .lines.wide { display: block; }
    .lines.narrow { display: none; }
    .note { --side: calc(50% - min(210px, 31svh)); top: calc(var(--y) / 4 * 1% - var(--fact-icon) / 2); width: auto; max-width: none; }
    .note strong { gap: 12px; font-size: 1.6rem; }
    .toxicity span { gap: 10px; }
    /* The line runs on from the text to the drawing. */
    .note strong::after, .note strong::before { height: 2px; background: var(--text); }
    .left { right: calc(100% - var(--side)); }
    .left strong::after { content: ''; flex: 1; min-width: 20px; }
    .right { left: calc(100% - var(--side)); right: 0; }
    .right strong::before { content: ''; flex: none; width: 36px; }
    .right p { margin-left: 102px; font-size: 1.1rem; }
    .have { position: absolute; bottom: 0; padding: 0 0 30px; }
    .have .button { width: auto; }
    .plantstage { padding-bottom: 14px; }
  }
</style>

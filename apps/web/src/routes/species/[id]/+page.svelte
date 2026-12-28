<script lang="ts">
  import { requestPersistence } from '#lib/pwa/install.svelte.ts';
  import { goto } from '$app/navigation';
  import { page } from '$app/state';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { getSpecies } from '#lib/plantdb/query.ts';
  import { checkPlant } from '#lib/check/check.ts';
  import Plant from '#lib/draw/Plant.svelte';
  import FactIcon from '#lib/plants/FactIcon.svelte';
  import { plantSpots } from '#lib/draw/plant.ts';
  import { recipeFor } from '#lib/draw/species.ts';
  import { suggestInterval } from '#lib/pwa/reminders.ts';
  import UserDbNotice from '#lib/plants/UserDbNotice.svelte';
  import { lastQuery } from '#lib/search/lastQuery.svelte.ts';
  import ActionIcon from '#lib/ui/ActionIcon.svelte';
  import { backTo } from '#lib/ui/back.svelte.ts';
  import IconButton from '#lib/ui/IconButton.svelte';
  import { userDb } from '#lib/userdb/index.svelte.ts';

  $effect(() => {
    void plantDb.load().catch(() => {});
  });

  const species = $derived(plantDb.db ? getSpecies(plantDb.db, page.params.id ?? '', i18n.language) : undefined);
  const t = $derived(i18n.t);
  const canCheck = $derived(!!(plantDb.db && species && checkPlant(plantDb.db, species.id, i18n.language)));
  const otherNames = $derived(species
    ? [...species.names[i18n.language], ...species.names[i18n.language === 'en' ? 'nl' : 'en'], ...species.names.la]
        .filter((n, i, all) => n !== species.primaryName && n !== species.scientificName && all.indexOf(n) === i)
    : []);
  const reportUrl = $derived(species
    ? `https://github.com/BiemansBusinessSolutions/bbs_redjeplant/issues/new?template=plant_data_correction.yml&scientific_name=${encodeURIComponent(species.scientificName)}`
    : '');

  function repotText(months: number): string {
    if (months >= 120) return t('species.repot_rarely');
    if (months === 12) return t('species.repot_every_year');
    return months % 12 === 0 ? t('species.repot_every_years', { years: months / 12 }) : t('species.repot_every', { months });
  }

  // On a wide screen the three facts point at the drawing: light at a leaf, toxicity at another, water at the pot.
  // `y` is the height of the text, in the drawing's units (300 by 400).
  const clamp = (v: number, min: number, max: number) => Math.min(max, Math.max(min, v));
  const spots = $derived(species ? plantSpots(recipeFor(species.scientificName)) : undefined);
  const facts = $derived(spots && [
    { y: clamp(spots.leafLeft.y, 70, 270), to: spots.leafLeft },
    { y: clamp(spots.leafRight.y, 40, 205), to: spots.leafRight },
    { y: spots.potRight.y, to: spots.potRight }
  ]);

  // Each line is one path from the text to its spot, measured on the page: the two never drift apart, whatever the
  // width of the window or the length of the words.
  let lines = $state<{ d: string; x: number; y: number }[]>([]);
  function pointAt(diagram: HTMLElement): (() => void) | undefined {
    const targets = facts;
    if (!targets) return;
    const drawing = diagram.querySelector('.drawing')!;
    const texts = [...diagram.querySelectorAll('.fact')];
    const draw = () => {
      const base = diagram.getBoundingClientRect();
      const plant = drawing.getBoundingClientRect();
      const unit = plant.width / 300;
      lines = texts.flatMap((text, i) => {
        const target = targets[i];
        if (!target) return [];
        const box = text.getBoundingClientRect();
        const x = plant.left - base.left + target.to.x * unit;
        const y = plant.top - base.top + target.to.y * unit;
        const height = plant.top - base.top + target.y * unit;
        const left = box.left < plant.left;
        const start = left ? box.right - base.left + 14 : box.left - base.left - 14;
        const edge = left ? Math.max(start, plant.left - base.left) : Math.min(start, plant.right - base.left);
        return [{ d: `M${start} ${height}H${edge}L${x} ${y}`, x, y }];
      });
    };
    const observer = new ResizeObserver(draw);
    for (const el of [diagram, drawing, ...texts]) observer.observe(el);
    return () => observer.disconnect();
  }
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

{#if !species}
  <IconButton class="back" look="quiet" icon="back" {...backTo(lastQuery.href, t('species.back'))} />
{/if}

{#if plantDb.error && !plantDb.db}
  <p class="card" role="alert">{t('search.error')}</p>
{:else if !plantDb.db}
  <p class="muted">{t('search.loading')}</p>
{:else if !species}
  <p class="card">{t('species.not_found')}</p>
{:else}
  <div class="plantstage bleed">
    <IconButton class="back" look="quiet" icon="back" {...backTo(lastQuery.href, t('species.back'))} />
    <h1 class={{ long: species.primaryName.length > 22 }}>{species.primaryName}</h1>
    <p class="latin">{species.scientificName}{#if species.care}, {i18n.inSentence(`category.${species.care.category}`)}{/if}</p>
    <div class="diagram" {@attach pointAt}>
      <div class="drawing">
        {#key species.id}<Plant species={species.scientificName} grow />{/key}
      </div>
      {#if c && facts}
        <svg class="lines" aria-hidden="true">
          {#each lines as line, i (i)}<path d={line.d} /><circle cx={line.x} cy={line.y} r="6" />{/each}
        </svg>
        <div class="notes">
          <div class="note left" style:--y={facts[0]!.y}>
            <strong class="fact"><FactIcon name={`light.${c.light}`} />{t(`light.${c.light}`)}</strong>
          </div>
          <div class="note right" style:--y={facts[1]!.y}>
            <strong class="fact">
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
          <div class="note right" style:--y={facts[2]!.y}>
            <strong class="fact"><FactIcon name={`water.${c.water_need}`} />{t('species.water_every', { days: waterDays ?? 7 })}</strong>
            <p>{t(`soil_moisture.${c.soil_moisture}`)}</p>
          </div>
        </div>
      {/if}
    </div>
    <div class="have">
      {#if userDb.status === 'ready'}
        <button class="button big" type="button" disabled={adding} onclick={() => addToMyPlants(species.id)}><ActionIcon name="add" />{t('plants.add')}</button>
      {:else if userDb.status !== 'loading' && userDb.status !== 'idle'}
        <UserDbNotice />
      {/if}
      {#if species.images.length}<IconButton icon="gallery" label={t('gallery.open')} href="/species/{species.id}/photos" />{/if}
      {#if canCheck}<IconButton icon="rescue" label={t('check.open')} word href="/check/{species.id}" />{/if}
      {#if addFailed}<p role="alert">{t('plants.action_failed')}</p>{/if}
    </div>
  </div>

  <div class="rest">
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

      <section class="about" aria-labelledby="about">
        <h2 id="about">{t('species.about')}</h2>
        {#if otherNames.length || species.family}
          <dl class="facts">
            {#if otherNames.length}<div><dt>{t('species.names')}</dt><dd>{otherNames.join(', ')}</dd></div>{/if}
            {#if species.family}<div><dt>{t('species.family_label')}</dt><dd>{species.family}</dd></div>{/if}
          </dl>
        {/if}
        {#each species.about as { section, text } (section)}
          {#if section !== 'about'}<h3>{t(`species.about.${section}`)}</h3>{/if}
          <p class="text">{text}</p>
        {/each}
        <p><a href={reportUrl} target="_blank" rel="noopener noreferrer">{t('species.report')}</a></p>
        <!-- The licences ask to say that the reference photo was made smaller. -->
        <details>
          <summary>{t('species.sources')}</summary>
          <ul>
            {#each species.sources as s (s.source)}
              <li>{#if s.url}<a href={s.url} target="_blank" rel="noopener noreferrer">{s.source}</a>{:else}{s.source}{/if}, {s.licence}, {s.retrievedOn}{#if s.field === 'image'}, {t('species.source_resized')}{/if}</li>
            {/each}
          </ul>
        </details>
      </section>
  </div>
{/if}

<style>
  /* Without room for lines: the plant on the left, the facts on the right. */
  .diagram { --fact-icon: 28px; --fact-gap: 8px; position: relative; display: grid; grid-template-columns: minmax(0, 1.06fr) minmax(0, 1fr); gap: 14px; align-items: center; margin-top: 18px; }
  .drawing { align-self: end; margin-left: -5%; }
  .notes { display: grid; gap: 20px; padding-bottom: 22px; line-height: 1.25; text-wrap: balance; }
  .fact, .toxicity span { display: flex; align-items: center; gap: var(--fact-gap); }
  .fact { min-height: var(--fact-icon); font-size: 1.14rem; font-weight: 800; letter-spacing: -0.03em; line-height: 1.05; }
  .toxicity { display: grid; gap: 6px; }
  .toxicity :global(svg + svg) { margin-left: -3px; }
  .note p { margin: 4px 0 0 calc(var(--fact-icon) + var(--fact-gap)); font-size: 0.96rem; }
  .lines { display: none; }
  @media (max-width: 359px) {
    .diagram { --fact-icon: 25px; --fact-gap: 6px; gap: 8px; }
    .fact { font-size: 1.02rem; }
    .note p { font-size: 0.88rem; }
  }
  @media (min-width: 600px) {
    .diagram { --fact-icon: 38px; --fact-gap: 11px; grid-template-columns: min(48%, 380px, max(230px, 44svh)) minmax(0, 1fr); gap: 5%; }
    .drawing { margin-left: 0; }
    .notes { gap: 30px; }
    .fact { font-size: 1.5rem; }
    .note p { font-size: 1.08rem; }
  }
  .have { position: relative; display: flex; flex-wrap: wrap; gap: 10px; padding: 22px 0 26px; }
  .have .button { flex: 1; padding: 0 16px; white-space: nowrap; }
  .have :global(.icon-button) { min-height: 64px; border-radius: 20px; }
  /* All in one row on a phone: the lifebuoy gets its word where there is room. */
  @media (max-width: 479px) {
    .have :global(.word) { display: none; }
    .have :global(.icon-button) { padding: 0 12px; }
  }
  .have p { flex-basis: 100%; margin: 0; }

  .rest { display: grid; gap: 0 64px; }
  section { margin-top: 40px; }
  .rows { margin: 0; }
  .rows > div { display: grid; grid-template-columns: 8.5rem 1fr; gap: 16px; padding: 10px 0; border-bottom: 1px solid var(--line); }
  .rows dt { color: var(--muted); }
  .rows dd { margin: 0; overflow-wrap: anywhere; }
  .facts { display: grid; gap: 14px; margin: 0 0 20px; }
  .facts dt { color: var(--muted); font-size: 0.92rem; }
  .facts dd { margin: 2px 0 0; overflow-wrap: anywhere; }
  .about { max-width: 65ch; }
  .about h3 { margin: 24px 0 0; font-size: 1.1rem; }
  .text { margin: 8px 0 0; }
  .text + p { margin-top: 24px; }
  summary { padding: 9px 0; cursor: pointer; }

  @media (min-width: 860px) {
    .rest { grid-template-columns: 1fr 1fr; }
  }
  /* Room for text on both sides: the facts stand around the plant and lines point at it. --side fits the longest one. */
  @media (min-width: 1024px) {
    .diagram { --fact-icon: 34px; --side: 320px; --plant: min(420px, 40svh, 100% - 2 * var(--side)); display: block; margin-top: -20px; }
    .drawing { width: var(--plant); margin: 0 auto; }
    .notes { display: contents; }
    .note { position: absolute; top: calc(var(--y) / 4 * 1% - var(--fact-icon) / 2); white-space: nowrap; }
    .left { right: calc(50% + var(--plant) / 2 + 34px); }
    .right { left: calc(50% + var(--plant) / 2 + 50px); right: 0; }
    .fact { width: fit-content; font-size: 1.3rem; }
    .toxicity { display: flex; flex-wrap: wrap; gap: 6px 18px; }
    .lines { position: absolute; inset: 0; display: block; width: 100%; height: 100%; overflow: visible; fill: none; stroke: var(--text); stroke-width: 2; }
    .lines circle { fill: var(--text); stroke: none; }
    .have { position: absolute; bottom: 0; padding: 0 0 30px; }
    .have .button { flex: none; padding: 0 30px 0 22px; }
    .plantstage { padding-bottom: 14px; }
  }
  @media (min-width: 1280px) {
    .diagram { --fact-icon: 42px; --side: 386px; }
    .fact { font-size: 1.6rem; }
    .note p { font-size: 1.1rem; }
  }
</style>

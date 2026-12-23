<script lang="ts">
  // The plant check: one symptom, a few questions made for this plant, and careful advice. [id] is the species;
  // ?plant= is set when the check is about a plant of your own.
  import { goto, pushState } from '$app/navigation';
  import { page } from '$app/state';
  import { ArrowLeft } from '@lucide/svelte';
  import { checkPlant, checkText, seasonOf, stepAt, symptomsOf } from '#lib/check/check.ts';
  import CheckPlantDrawing from '#lib/check/CheckPlantDrawing.svelte';
  import { DRAWN_SYMPTOMS, type DrawnSymptom } from '#lib/draw/symptoms.ts';
  import { CHECK_MESSAGES } from '#lib/check/messages.ts';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { getSpecies } from '#lib/plantdb/query.ts';
  import { localToday } from '#lib/plants/format.ts';
  import { requestPersistence } from '#lib/pwa/install.svelte.ts';
  import { userDb } from '#lib/userdb/index.svelte.ts';
  import type { PlantRow } from '#lib/userdb/repo.ts';

  const MAX_STEPS = 5;
  const t = $derived(i18n.t);
  const id = $derived(page.params.id ?? '');
  const plantId = $derived(page.url.searchParams.get('plant'));
  const home = $derived(plantId ? `/plants/${plantId}` : `/species/${id}`);

  $effect(() => {
    void plantDb.load().catch(() => {});
  });

  let own = $state.raw<PlantRow | undefined>(undefined);
  $effect(() => {
    if (!plantId || userDb.status !== 'ready') return;
    userDb.call('getPlant', plantId).then((row) => (own = row ?? undefined), () => {});
  });

  const db = $derived(plantDb.db);
  const species = $derived(db ? getSpecies(db, id, i18n.language) : undefined);
  const check = $derived(db ? checkPlant(db, id, i18n.language) : undefined);
  const name = $derived(own?.nickname ?? species?.primaryName ?? '');
  const tiles = $derived(db && check ? symptomsOf(db, check, seasonOf(localToday())) : []);
  const drawnTiles = $derived(tiles.filter((s) => isDrawn(s.id)));
  const otherTiles = $derived(tiles.filter((s) => !isDrawn(s.id)));

  // Every answer is a step in the browser's history, so Back goes to the previous question.
  const taken = $derived(page.state.check ?? []);
  const symptom = $derived(taken[0]?.answer);
  const node = $derived(taken.at(-1)?.node);
  const step = $derived(db && node !== undefined ? stepAt(db, node) : undefined);

  function isDrawn(s: string | undefined): s is DrawnSymptom {
    return DRAWN_SYMPTOMS.some((d) => d === s);
  }
  const text = (key: string) => (check ? checkText(CHECK_MESSAGES[i18n.language], key, check) : undefined);

  function take(question: string, answer: string, to: number): void {
    pushState('', { ...page.state, check: [...taken, { question, answer, node: to }] });
    scrollTo(0, 0);
  }
  /** Every next question is read out, and the keyboard goes on from there. */
  function focusAfterStep(heading: HTMLElement): void {
    if (node !== undefined) heading.focus({ preventScroll: true });
  }
  const answerText = (s: { question: string; answer: string }) =>
    s.question === 'symptom' ? text(`symptom.${s.answer}`)
    : s.answer === 'unknown' ? text('answer.unknown')
    : text(`answer.${s.question}.${s.answer}`);
  const answered = $derived(taken.filter((s) => s.question !== 'normal'));

  let adding = $state(false);
  let addFailed = $state(false);
  async function add(): Promise<void> {
    adding = true;
    addFailed = false;
    try {
      const added = await userDb.call('addPlant', { speciesId: id });
      void requestPersistence();
      await goto(`/plants/${added}`, { state: { added: true } });
    } catch {
      addFailed = true;
    } finally {
      adding = false;
    }
  }
</script>

<svelte:head><title>{t('check.title')}{name ? `: ${name}` : ''} · {t('app.name')}</title></svelte:head>

{#snippet drawing(shown: DrawnSymptom | undefined)}
  <CheckPlantDrawing species={species?.scientificName ?? ''} seed={own?.id} look={own?.look} symptom={shown} />
{/snippet}

{#snippet steps(cause: string)}
  <ol>
    {#each (text(`cause.${cause}.steps`) ?? '').split('\n') as line (line)}<li>{line}</li>{/each}
  </ol>
{/snippet}

<div class="check">
  {#if taken.length}
    <button type="button" class="back" onclick={() => history.back()}><ArrowLeft size={20} aria-hidden="true" />{t('check.previous')}</button>
  {:else}
    <a class="back" href={home}><ArrowLeft size={20} aria-hidden="true" />{name || t('species.back')}</a>
  {/if}

  {#if plantDb.error && !db}
    <p class="card" role="alert">{t('search.error')}</p>
  {:else if !db}
    <p class="muted">{t('search.loading')}</p>
  {:else if !species}
    <p class="card">{t('species.not_found')}</p>
  {:else if !check}
    <p class="card">{t('check.unavailable')}</p>
  {:else if !step || step.type === 'question'}
    <p class="sr-only">{t('check.progress', { step: answered.length + 1, max: MAX_STEPS })}</p>
    <div class="progress" aria-hidden="true">
      {#each { length: MAX_STEPS }, i}<i class={{ on: i <= answered.length }}></i>{/each}
    </div>
    {#if !step}
      <h1 tabindex="-1" {@attach focusAfterStep}>{t('check.what')}</h1>
      <div class="tiles">
        {#each drawnTiles as s (s.id)}
          <button type="button" onclick={() => take('symptom', s.id, s.node)}>{@render drawing(isDrawn(s.id) ? s.id : undefined)}<span>{text(`symptom.${s.id}`)}</span></button>
        {/each}
      </div>
      <div class="more">
        {#each otherTiles as s (s.id)}
          <button type="button" onclick={() => take('symptom', s.id, s.node)}>{text(`symptom.${s.id}`)}</button>
        {/each}
      </div>
    {:else}
      <div class="ask">
        <div class="plant">{@render drawing(isDrawn(symptom) ? symptom : undefined)}<p>{name}</p></div>
        <div>
          <h1 tabindex="-1" {@attach focusAfterStep}>{text(`question.${step.id}`)}</h1>
          {#if text(`question.${step.id}.hint`)}<p class="hint">{text(`question.${step.id}.hint`)}</p>{/if}
          <div class="answers">
            {#each step.answers as a (a.id)}
              <button type="button" class={{ unknown: a.id === 'unknown' }} onclick={() => take(step.id, a.id, a.node)}>{answerText({ question: step.id, answer: a.id })}</button>
            {/each}
          </div>
        </div>
      </div>
    {/if}
  {:else}
    <div class="ask">
      <div class="plant">{@render drawing(isDrawn(symptom) ? symptom : undefined)}<p>{name}</p></div>
      <div class="advice">
        {#if step.kind === 'one'}
          <h1 tabindex="-1" {@attach focusAfterStep}>{text(`cause.${step.causes[0]}.likely`)}</h1>
          <h2>{t('check.do')}</h2>
          {@render steps(step.causes[0]!)}
        {:else}
          <h1 tabindex="-1" {@attach focusAfterStep}>{text(`result.${step.kind}.title`)}</h1>
          <p class="hint">{text(`result.${step.kind}.text`)}</p>
          {#if step.kind === 'feel_soil_first' && step.causes.length}<p class="hint"><strong>{t('check.also')}</strong></p>{/if}
          {#each step.causes as cause (cause)}
            <section>
              <h2>{text(`cause.${cause}.name`)}</h2>
              {@render steps(cause)}
            </section>
          {/each}
        {/if}

        <div class="after">
          {#if step.next !== undefined}
            <button type="button" class="button" onclick={() => take('normal', 'other', step.next!)}>{text('result.normal.more')}</button>
          {/if}
          {#if plantId}
            <a class={['button', { secondary: step.next !== undefined }]} href={home}>{t('check.done')}</a>
          {/if}
        </div>

        {#if !plantId && userDb.status === 'ready'}
          <div class="own card">
            <h2>{t('check.own')}</h2>
            <p>{t('check.own_text')}</p>
            <button type="button" class="button" disabled={adding} onclick={add}>{t('plants.add')}</button>
            {#if addFailed}<p role="alert">{t('plants.action_failed')}</p>{/if}
          </div>
        {/if}

        <details>
          <summary>{t('check.answers')}</summary>
          <dl>
            {#each answered as s (s.question)}
              <div><dt>{s.question === 'symptom' ? t('check.what') : text(`question.${s.question}`)}</dt><dd>{answerText(s)}</dd></div>
            {/each}
          </dl>
          <button type="button" class="again" onclick={() => history.go(-taken.length)}>{t('check.again')}</button>
        </details>
      </div>
    </div>
  {/if}
</div>

<style>
  .check { max-width: 860px; margin: 0 auto; }
  button:not(.button) { font: inherit; color: var(--text); cursor: pointer; }
  button.back { padding: 0; border: 0; background: none; }
  h1 { margin: 18px 0 12px; font-size: clamp(2.1rem, 1.6rem + 2.4vw, 3.2rem); }
  h1:focus { outline: none; }
  h2 { font-size: 1.4rem; margin: 26px 0 10px; }
  .hint { margin: 0 0 8px; max-width: 34em; }
  .progress { display: flex; gap: 6px; margin-top: 8px; }
  .progress i { flex: 1; height: 6px; border-radius: 3px; background: var(--floor); }
  .progress .on { background: var(--text); }

  .tiles { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; margin-top: 18px; }
  .tiles button:not(.button) { display: flex; flex-direction: column; align-items: center; justify-content: space-between; gap: 8px; padding: 14px 10px; border: 3px solid transparent; border-radius: 18px; background: var(--surface); font-weight: 700; line-height: 1.15; }
  .tiles button :global(svg) { width: min(100%, 116px); }
  .tiles button:hover, .answers button:hover { border-color: var(--text); }
  .more { display: flex; flex-wrap: wrap; gap: 10px; margin-top: 14px; }
  .more button:not(.button) { min-height: 48px; padding: 0 18px; border: 2px solid var(--text); border-radius: var(--rjp-radius-md); background: none; font-weight: 700; }
  .more button:hover { background: var(--floor); }

  .plant { width: 132px; margin: 14px auto 0; text-align: center; }
  .plant p { margin: 6px -60px 0; color: var(--muted); line-height: 1.2; }
  .answers { display: grid; gap: 10px; margin-top: 20px; }
  .answers button:not(.button) { min-height: 58px; padding: 10px 18px; border: 3px solid transparent; border-radius: 16px; background: var(--surface); font-size: 1.08rem; font-weight: 700; line-height: 1.2; text-align: left; }
  .answers button.unknown:not(.button) { border: 2px solid var(--control); background: none; font-weight: 500; }

  ol { display: grid; gap: 10px; margin: 0; padding-left: 1.4em; max-width: 34em; }
  li { padding-left: 4px; }
  li::marker { font-weight: 800; }
  .after { display: flex; flex-wrap: wrap; gap: 12px; margin-top: 28px; }
  .after:empty { display: none; }
  .own { margin-top: 28px; }
  .own h2 { margin-top: 0; }
  .own p { margin: 0 0 14px; }
  details { margin-top: 28px; }
  summary { padding: 9px 0; cursor: pointer; }
  dl { margin: 0; }
  dl > div { padding: 10px 0; border-bottom: 1px solid var(--line); }
  dt { color: var(--muted); }
  dd { margin: 0; font-weight: 600; }
  button.again:not(.button) { min-height: var(--tap); margin-top: 8px; padding: 0; border: 0; background: none; font-weight: 600; text-decoration: underline; text-underline-offset: 4px; }

  @media (min-width: 700px) {
    .tiles { grid-template-columns: repeat(3, minmax(0, 1fr)); }
    .tiles button :global(svg) { width: min(100%, 150px); }
    .ask { display: grid; grid-template-columns: 220px minmax(0, 1fr); gap: 56px; align-items: start; }
    .plant { width: 100%; margin: 24px 0 0; }
    .plant p { margin-inline: 0; }
  }
</style>

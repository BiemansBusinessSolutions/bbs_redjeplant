<script lang="ts">
  // The plant check: one symptom, a few questions made for this plant, and careful advice. [id] is the species;
  // ?plant= is set when the check is about a plant of your own, and ?symptom= when it goes on from an earlier check.
  import { goto, pushState, replaceState } from '$app/navigation';
  import { page } from '$app/state';
  import { ArrowLeft } from '@lucide/svelte';
  import { checkPlant, checkText, foundText, seasonOf, skipKnown, stepAt, symptomsOf, type Taken } from '#lib/check/check.ts';
  import { knownAnswers, review, type Answer } from '#lib/check/history.ts';
  import CheckPlantDrawing from '#lib/check/CheckPlantDrawing.svelte';
  import { DRAWN_SYMPTOMS, type DrawnSymptom } from '#lib/draw/symptoms.ts';
  import { CHECK_MESSAGES } from '#lib/check/messages.ts';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { getSpecies } from '#lib/plantdb/query.ts';
  import { asWritten, localToday } from '#lib/plants/format.ts';
  import { requestPersistence } from '#lib/pwa/install.svelte.ts';
  import { userDb } from '#lib/userdb/index.svelte.ts';
  import type { CheckRow, PlantRow } from '#lib/userdb/repo.ts';
  import { localTimestamp } from '#lib/userdb/time.ts';

  const MAX_STEPS = 5;
  const t = $derived(i18n.t);
  const id = $derived(page.params.id ?? '');
  const plantId = $derived(page.url.searchParams.get('plant'));
  const home = $derived(plantId ? `/plants/${plantId}` : `/species/${id}`);

  $effect(() => {
    void plantDb.load().catch(() => {});
  });

  const today = localToday();
  let own = $state.raw<PlantRow | undefined>(undefined);
  let past = $state.raw<CheckRow[]>([]);
  let known = $state.raw<Record<string, string>>({});
  $effect(() => {
    if (!plantId || userDb.status !== 'ready') return;
    Promise.all([userDb.call('getPlant', plantId), userDb.call('listCareEvents', plantId), userDb.call('listChecks', plantId)]).then(([row, events, checks]) => {
      past = checks;
      known = knownAnswers(row?.look.light ?? null, events.map((e) => ({ type: e.type, occurred_at: e.occurredAt })), today);
      own = row ?? undefined;
    }, () => {});
  });

  const db = $derived(plantDb.db);
  const species = $derived(db ? getSpecies(db, id, i18n.language) : undefined);
  const check = $derived(db ? checkPlant(db, id, i18n.language) : undefined);
  const name = $derived(own?.nickname ?? species?.primaryName ?? '');
  const tiles = $derived(db && check ? symptomsOf(db, check, seasonOf(today)) : []);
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

  const steps = (question: string, answer: string, to: number): Taken[] => [{ question, answer, node: to }, ...(db ? skipKnown(db, to, known) : [])];
  function take(question: string, answer: string, to: number): void {
    pushState('', { ...page.state, check: [...taken, ...steps(question, answer, to)] });
    scrollTo(0, 0);
  }
  function again(): void {
    pushState('', { ...page.state, check: [] });
    scrollTo(0, 0);
  }
  // Going on from an earlier check, the symptom is chosen already.
  let started = false;
  $effect(() => {
    const tile = tiles.find((s) => s.id === page.url.searchParams.get('symptom'));
    if (started || !own || !tile) return;
    started = true;
    if (!taken.length) replaceState('', { ...page.state, check: steps('symptom', tile.id, tile.node) });
  });
  /** Every next question is read out, and the keyboard goes on from there. */
  function focusAfterStep(heading: HTMLElement): void {
    if (node !== undefined) heading.focus({ preventScroll: true });
  }
  const answerText = (s: { question: string; answer: string }) =>
    s.question === 'symptom' ? text(`symptom.${s.answer}`)
    : s.answer === 'unknown' ? text('answer.unknown')
    : text(`answer.${s.question}.${s.answer}`);
  const answered = $derived(taken.filter((s) => s.question !== 'normal' && !s.known));
  const knew = $derived(taken.filter((s) => s.known));

  // What the check found, now that earlier advice did or did not help. It is kept with a plant of your own.
  const answers = $derived(taken.filter((s) => s.question !== 'symptom' && s.question !== 'normal').map((s): Answer => [s.question, s.answer]));
  const advice = $derived(step?.type === 'result' && step.kind !== 'normal' && symptom
    ? review({ result: step.kind, causes: step.causes }, symptom, answers, past, today) : undefined);
  const earlier = $derived(past.filter((p) => p.occurred_at.slice(0, 10) !== today));
  const record = () => (advice && symptom ? { ...advice, symptom, answers, occurredAt: localTimestamp() } : undefined);

  let kept = '';
  let keepFailed = $state(false);
  $effect(() => {
    const check = own && record();
    const path = JSON.stringify([symptom, answers]);
    if (!own || !check || kept === path) return;
    kept = path;
    userDb.call('saveCheck', own.id, check).then(() => (keepFailed = false), () => (keepFailed = true));
  });

  const dates = $derived(new Intl.DateTimeFormat(i18n.language === 'nl' ? 'nl-NL' : 'en-GB', { dateStyle: 'long', timeZone: 'UTC' }));

  let adding = $state(false);
  let addFailed = $state(false);
  async function add(): Promise<void> {
    adding = true;
    addFailed = false;
    try {
      const added = await userDb.call('addPlant', { speciesId: id });
      const check = record();
      if (check) await userDb.call('saveCheck', added, check);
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

{#snippet todo(cause: string)}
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
        {#if advice?.result === 'one'}
          <h1 tabindex="-1" {@attach focusAfterStep}>{text(`cause.${advice.causes[0]}.likely`)}</h1>
          <h2>{t('check.do')}</h2>
          {@render todo(advice.causes[0]!)}
        {:else}
          <h1 tabindex="-1" {@attach focusAfterStep}>{text(`result.${advice?.result ?? 'normal'}.title`)}</h1>
          <p class="hint">{text(`result.${advice?.result ?? 'normal'}.text`)}</p>
          {#if advice?.result === 'feel_soil_first' && advice.causes.length}<p class="hint"><strong>{t('check.also')}</strong></p>{/if}
          {#each advice?.causes ?? [] as cause (cause)}
            <section>
              <h2>{text(`cause.${cause}.name`)}</h2>
              {@render todo(cause)}
            </section>
          {/each}
        {/if}
        {#if keepFailed}
          <p role="alert">{t('plants.action_failed')}</p>
        {:else if own && advice?.causes.length && advice.result !== 'feel_soil_first'}
          <p class="kept">{t('check.kept')}</p>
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
            <p>{t(advice ? 'check.own_check' : 'check.own_text')}</p>
            <button type="button" class="button" disabled={adding} onclick={add}>{t('plants.add')}</button>
            {#if addFailed}<p role="alert">{t('plants.action_failed')}</p>{/if}
          </div>
        {/if}

        {#if earlier.length}
          <section class="earlier">
            <h2>{t('check.earlier')}</h2>
            <ul>
              {#each earlier as p (p.id)}
                <li><span>{dates.format(asWritten(p.occurred_at))}</span><strong>{text(`symptom.${p.symptom}`)}</strong><span>{foundText(CHECK_MESSAGES[i18n.language], p, check)}{#if p.outcome}, {t(`check.outcome.${p.outcome}`)}{/if}</span></li>
              {/each}
            </ul>
          </section>
        {/if}

        {#if knew.length}
          <h2>{t('check.known')}</h2>
          <dl>
            {#each knew as s (s.question)}<div><dt>{text(`question.${s.question}`)}</dt><dd>{answerText(s)}</dd></div>{/each}
          </dl>
        {/if}

        <details>
          <summary>{t('check.answers')}</summary>
          <dl>
            {#each answered as s (s.question)}
              <div><dt>{s.question === 'symptom' ? t('check.what') : text(`question.${s.question}`)}</dt><dd>{answerText(s)}</dd></div>
            {/each}
          </dl>
          <button type="button" class="again" onclick={() => again()}>{t('check.again')}</button>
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
  .kept { margin: 24px 0 0; }
  .earlier ul { list-style: none; margin: 0; padding: 0; }
  .earlier li { display: grid; padding: 10px 0; border-bottom: 1px solid var(--line); line-height: 1.35; }
  .earlier li span:first-child { color: var(--muted); }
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

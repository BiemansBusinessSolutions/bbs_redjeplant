<script lang="ts">
  import { goto } from '$app/navigation';
  import { page } from '$app/state';
  import { ArrowLeft, Bug, CircleAlert, CircleCheck, FlaskConical, LifeBuoy, Move, Scissors, Shovel, Trash2 } from '@lucide/svelte';
  import type { Component } from 'svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { getSpecies } from '#lib/plantdb/query.ts';
  import { checkPlant, checkText, foundText } from '#lib/check/check.ts';
  import { followUp, type Outcome } from '#lib/check/history.ts';
  import { CHECK_MESSAGES } from '#lib/check/messages.ts';
  import { buildAdvice } from '#lib/advice/advice.ts';
  import { asWritten, daysAgo, localToday } from '#lib/plants/format.ts';
  import { ACTS, type Act } from '#lib/draw/life.ts';
  import type { Done } from '#lib/draw/playing.svelte.ts';
  import MyPlant from '#lib/plants/MyPlant.svelte';
  import { thirst, thirstText, waterInterval } from '#lib/plants/thirst.ts';
  import { rhythmOffer, suggestRhythm, tooDark, waterAmount } from '#lib/plants/watering.ts';
  import UserDbNotice from '#lib/plants/UserDbNotice.svelte';
  import { Toast } from '#lib/ui/toast.svelte.ts';
  import UndoToast from '#lib/ui/UndoToast.svelte';
  import { userDb } from '#lib/userdb/index.svelte.ts';
  import { REMINDER_KINDS, suggestInterval } from '#lib/pwa/reminders.ts';
  import type { CareEventRow, CareEventType, CheckRow, PlantRow, ReminderKind, ReminderRow } from '#lib/userdb/repo.ts';
  import { localTimestamp } from '#lib/userdb/time.ts';

  // Watering has its own, larger button: it is what people log most.
  const QUICK: { type: CareEventType; icon: Component }[] = [
    { type: 'fertilised', icon: FlaskConical },
    { type: 'repotted', icon: Shovel },
    { type: 'pruned', icon: Scissors },
    { type: 'pest_treated', icon: Bug },
    { type: 'moved', icon: Move }
  ];

  const id = $derived(page.params.id ?? '');
  const t = $derived(i18n.t);

  // undefined while loading, null when the plant does not exist (or was removed).
  let plant = $state.raw<PlantRow | null | undefined>(undefined);
  let events = $state.raw<CareEventRow[]>([]);
  let reminders = $state.raw<ReminderRow[]>([]);
  let checks = $state.raw<CheckRow[]>([]);
  let loadFailed = $state(false);

  $effect(() => {
    if (userDb.status !== 'ready') return;
    void userDb.revision;
    const plantId = id;
    let current = true;
    Promise.all([userDb.call('getPlant', plantId), userDb.call('listCareEvents', plantId), userDb.call('listReminders', plantId), userDb.call('listChecks', plantId)]).then(
      ([p, e, r, c]) => {
        if (!current) return;
        plant = p ?? null;
        events = e;
        reminders = r;
        checks = c;
        loadFailed = false;
      },
      () => {
        if (current) loadFailed = true;
      }
    );
    return () => {
      current = false;
    };
  });

  $effect(() => {
    if (plant?.speciesId) void plantDb.load().catch(() => {});
  });

  const species = $derived(plant?.speciesId && plantDb.db ? getSpecies(plantDb.db, plant.speciesId, i18n.language) : undefined);
  const check = $derived(plantDb.db && species ? checkPlant(plantDb.db, species.id, i18n.language) : undefined);
  const checkWords = (key: string) => checkText(CHECK_MESSAGES[i18n.language], key, check);
  const foundIn = (c: CheckRow) => foundText(CHECK_MESSAGES[i18n.language], c, check);
  // Two weeks after a check: how did it go?
  const askAbout = $derived(check ? followUp(checks, localToday()) : undefined);
  const name = $derived(
    plant?.nickname ?? species?.primaryName ?? (plant?.speciesId && !plantDb.db && !plantDb.error ? '…' : t('plants.unknown_species'))
  );

  const watered = $derived.by(() => {
    const last = events.find((e) => e.type === 'watered');
    if (!last) return t('plants.never_watered');
    const days = daysAgo(last.occurredAt, localToday());
    return days <= 0 ? t('plants.watered_today') : days === 1 ? t('plants.watered_yesterday') : t('plants.watered_days_ago', { days });
  });

  const waterReminder = $derived(reminders.find((r) => r.kind === 'water'));
  const thirsty = $derived(plant ? thirst(plant, species?.care, waterReminder, localToday()) : { days: null, wet: false, droop: 0 });
  const wantsWater = $derived(thirsty.days !== null && thirsty.days <= 0);
  const advice = $derived(species?.care ? buildAdvice(species.care, events, localToday(), undefined, thirsty.days !== null && !wantsWater) : undefined);
  const amount = $derived(waterAmount(species, plant?.look.potDiameterCm ?? null));

  // The days between waterings: what we suggest and why, what the user chose, and what their log says.
  const interval = $derived(plant ? waterInterval(plant, species?.care, waterReminder) : null);
  const suggested = $derived(plant && species?.care ? suggestRhythm(species.care, plant.look) : null);
  const offer = $derived(plant && interval ? rhythmOffer(events, interval, plant.rhythmSince) : null);
  const dark = $derived(!!plant && !!species?.care && tooDark(species.care, plant.look.light));
  const next = $derived(thirstText(thirsty));

  // The last quick log or deleted event, offered for undo for a few seconds; or a failed action.
  const toast = new Toast();

  /** Runs a write; a failure shows the "that didn't work" toast instead of an unhandled rejection. */
  async function attempt(action: () => Promise<void>): Promise<void> {
    try {
      await action();
    } catch {
      toast.show({ text: t('plants.action_failed') });
    }
  }

  /** What the drawing shows: the plant gets water, food, a new pot. */
  let done = $state.raw<Done | undefined>(undefined);
  let drawing = $state<HTMLElement>();

  const log = (type: CareEventType) =>
    attempt(async () => {
      done = type in ACTS ? { kind: type as Act } : undefined;
      // On a phone the drawing can be out of sight.
      if (done) drawing?.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
      try {
        const eventId = await userDb.call('logCare', id, type, localTimestamp());
        toast.show({ text: t('plants.logged', { event: i18n.inSentence(`care_event.${type}`) }), undo: () => { done = undefined; void undo('deleteCareEvent', eventId); } });
      } catch (error) {
        done = undefined;
        throw error;
      }
    });

  const acceptRhythm = (own: number | null, days: number) => attempt(async () => void (await userDb.call('setRhythm', id, own, days)));
  const keepRhythm = () => attempt(async () => void (await userDb.call('keepRhythm', id)));

  const deleteEvent = (e: CareEventRow) =>
    attempt(async () => {
      await userDb.call('deleteCareEvent', e.id);
      toast.show({ text: t('plants.event_deleted', { event: i18n.inSentence(`care_event.${e.type}`) }), undo: () => void undo('restoreCareEvent', e.id) });
    });

  /** The overview links to this question, which comes after the plant itself. */
  const showAsked = (section: HTMLElement) => {
    if (page.url.hash === '#how') section.scrollIntoView({ block: 'center' });
  };
  const answerFollowUp = (c: CheckRow, outcome: Outcome) =>
    attempt(async () => {
      await userDb.call('setOutcome', c.id, outcome);
      if (outcome === 'same') await goto(`/check/${species?.id}?plant=${id}&symptom=${c.symptom}`);
      else toast.show({ text: t('check.noted'), undo: () => { toast.clear(); void attempt(() => userDb.call('setOutcome', c.id, null)); } });
    });

  const deleteCheck = (c: CheckRow) =>
    attempt(async () => {
      await userDb.call('deleteCheck', c.id);
      toast.show({ text: t('plants.event_deleted', { event: i18n.inSentence('check.title') }), undo: () => void undo('restoreCheck', c.id) });
    });

  // The care log and the checks together, newest first.
  const past = $derived(
    [
      ...events.map((e) => ({ id: e.id, at: e.occurredAt, what: t(`care_event.${e.type}`), more: e.note, remove: () => deleteEvent(e) })),
      ...checks.map((c) => ({
        id: c.id, at: c.occurred_at, what: checkWords(`symptom.${c.symptom}`) ?? t('check.title'),
        more: foundIn(c) + (c.outcome ? `, ${t(`check.outcome.${c.outcome}`)}` : ''), remove: () => deleteCheck(c)
      }))
    ].toSorted((a, b) => Date.parse(b.at) - Date.parse(a.at))
  );

  function undo(method: 'deleteCareEvent' | 'restoreCareEvent' | 'restoreCheck', eventId: string): Promise<void> {
    toast.clear();
    return attempt(() => userDb.call(method, eventId));
  }

  $effect(() => () => toast.clear());

  const formatter = $derived(
    new Intl.DateTimeFormat(i18n.locale, { dateStyle: 'medium', timeStyle: 'short', timeZone: 'UTC' })
  );
  /** Date and time as the user experienced them (the offset as written, not the device's zone). */
  const when = (occurredAt: string) => formatter.format(asWritten(occurredAt));

  // Edit form.
  let nickname = $state('');
  let location = $state('');
  let saved = $state(false);
  let editedId: string | undefined;
  $effect(() => {
    if (plant && plant.id !== editedId) {
      editedId = plant.id;
      nickname = plant.nickname ?? '';
      location = plant.location ?? '';
    }
  });

  function save(event: SubmitEvent): Promise<void> {
    event.preventDefault();
    return attempt(async () => {
      await userDb.call('updatePlant', id, { nickname, location });
      saved = true;
    });
  }

  // Reminders: one row per kind; the interval field starts at the stored value or the suggestion.
  const reminderOf = (kind: ReminderKind) => reminders.find((r) => r.kind === kind);
  // What a reminder asks for today belongs in the advice, or the page would say there is nothing to do.
  const due = $derived(reminders.filter((r) => r.nextDueAt <= localToday()));
  const tasks = $derived(REMINDER_KINDS.filter((kind) => due.some((r) => r.kind === kind) || (kind === 'water' && wantsWater)));
  let intervals = $state<Partial<Record<ReminderKind, number>>>({});
  $effect(() => {
    for (const kind of REMINDER_KINDS) {
      const stored = reminderOf(kind)?.intervalDays;
      if (stored !== undefined) intervals[kind] = stored;
      else if (intervals[kind] === undefined) {
        const days = kind === 'water' ? interval : suggestInterval(kind, species?.care);
        if (days !== null) intervals[kind] = days;
      }
    }
  });
  const validInterval = (n: number | undefined): n is number => Number.isInteger(n) && (n as number) >= 1 && (n as number) <= 3650;

  const toggleReminder = (kind: ReminderKind, on: boolean) =>
    attempt(async () => {
      const days = intervals[kind] ?? 7;
      if (on) await userDb.call('setReminder', id, kind, validInterval(days) ? days : 7);
      else await userDb.call('deleteReminder', id, kind);
    });

  const changeInterval = (kind: ReminderKind) =>
    attempt(async () => {
      const days = intervals[kind];
      if (reminderOf(kind) && validInterval(days)) await userDb.call('setReminder', id, kind, days);
    });

  const dueFormatter = $derived(new Intl.DateTimeFormat(i18n.locale, { day: 'numeric', month: 'long', timeZone: 'UTC' }));
  function dueText(nextDueAt: string): string {
    const today = localToday();
    if (nextDueAt <= today) return t('reminders.due_now');
    return t('reminders.next', { date: dueFormatter.format(new Date(`${nextDueAt}T00:00:00Z`)) });
  }

  let confirmingRemove = $state(false);
  const remove = () =>
    attempt(async () => {
      await userDb.call('deletePlant', id);
      await goto('/');
    });
</script>

<svelte:head><title>{plant ? name : t('plants.title')} · {t('app.name')}</title></svelte:head>

{#if !plant}
  <a class="back" href="/"><ArrowLeft size={20} aria-hidden="true" />{t('plants.back')}</a>
{/if}

{#if userDb.status !== 'ready'}
  <UserDbNotice />
{:else if loadFailed}
  <p class="card" role="alert">{t('userdb.error')}</p>
{:else if plant === undefined}
  <p class="muted" aria-live="polite">{t('userdb.loading')}</p>
{:else if plant === null}
  <p class="card">{t('plants.not_found')}</p>
{:else}
  <div class="plantstage bleed">
    <a class="back" href="/"><ArrowLeft size={20} aria-hidden="true" />{t('plants.back')}</a>
    <div class="cols">
      <div class="now">
        {#if page.state.added}<p class="added" role="status">{t('plants.added')}</p>{/if}
        <h1 class={{ long: name.length > 14 }}>{name}</h1>
        {#if species}
          <p class="latin">{species.scientificName}{#if plant.location}, {plant.location}{/if}<br /><a href="/species/{species.id}">{t('plants.species_link')}</a></p>
        {/if}
        <p class="next">{#if next}<strong>{t(next.key, next.params)}</strong>{/if}<span>{watered}</span></p>
        {#if amount}<p class="amount">{t('water.amount', { ml: amount })}</p>{/if}
        <button type="button" class="button big" onclick={() => log('watered')}>{t('plants.water_now')}</button>
        {#if wantsWater}<button type="button" class="button secondary big" onclick={() => log('soil_wet')}>{t('water.still_wet')}</button>{/if}
        {#if check && species}<a class="button big secondary save" href="/check/{species.id}?plant={plant.id}"><LifeBuoy size={24} aria-hidden="true" />{t('check.open')}</a>{/if}
        <p class="look"><a href="/plants/{plant.id}/look">{t('look.open')}</a></p>
      </div>
      <div class="drawing" bind:this={drawing}><MyPlant id={plant.id} species={species?.scientificName ?? ''} look={plant.look} photoId={plant.photoId} droop={thirsty.droop} act={done} /></div>
    </div>
  </div>

  {#if askAbout}
    <section class="card offer" aria-labelledby="how" {@attach showAsked}>
      <h2 id="how">{checkWords(`again.${askAbout.symptom}`)}</h2>
      <p>{t('check.last_time', { date: dueFormatter.format(asWritten(askAbout.occurred_at)), found: foundIn(askAbout) })}</p>
      <div class="actions">
        <button type="button" class="button" onclick={() => answerFollowUp(askAbout, 'better')}>{checkWords('again.no')}</button>
        <button type="button" class="button" onclick={() => answerFollowUp(askAbout, 'same')}>{checkWords('again.yes')}</button>
        <button type="button" class="button secondary" onclick={() => answerFollowUp(askAbout, 'unknown')}>{checkWords('answer.unknown')}</button>
      </div>
    </section>
  {/if}

  {#if offer}
    <section class="card offer" aria-labelledby="offer" role="status">
      <h2 id="offer">{t('rhythm.title')}</h2>
      <p>{t(`rhythm.${offer.kind}`, { days: offer.days })}</p>
      <div class="actions">
        <button type="button" class="button" onclick={() => acceptRhythm(offer.days, offer.days)}>{t('rhythm.every', { days: offer.days })}</button>
        <button type="button" class="button secondary" onclick={keepRhythm}>{t('rhythm.keep')}</button>
      </div>
    </section>
  {/if}

  <section class="else" aria-labelledby="else">
    <h2 id="else">{t('plants.log_other')}</h2>
    <div class="quick">
      {#each QUICK as q (q.type)}
        <button type="button" onclick={() => log(q.type)}><q.icon size={20} aria-hidden="true" />{t(`care_event.${q.type}`)}</button>
      {/each}
    </div>
  </section>

  <div class="rest">
    <div>
      <section aria-labelledby="advice">
        <h2 id="advice">{t('advice.title')}</h2>
        {#if plant.speciesId && !plantDb.db && !plantDb.error}
          <p class="muted" aria-live="polite">{t('userdb.loading')}</p>
        {:else if !advice || !species?.care}
          <p class="card">{t('advice.no_profile')}</p>
        {:else}
          <div class="advice">
            {#each tasks as kind (kind)}
              <p class="status warn-text"><CircleAlert size={22} aria-hidden="true" /><strong>{t(`reminders.task.${kind}`)}</strong></p>
            {/each}
            {#if dark}
              <p class="status warn-text"><CircleAlert size={22} aria-hidden="true" /><strong>{t('advice.too_dark')}</strong></p>
            {/if}
            {#if advice.urgent.length === 0 && tasks.length === 0 && !dark}
              <p class="status ok"><CircleCheck size={22} aria-hidden="true" />{t('advice.nothing_urgent')}</p>
            {:else if advice.urgent.length > 0}
              <ul class="urgent">
                {#each advice.urgent as item (item.rule_id)}
                  <li>
                    <p class="status warn-text"><CircleAlert size={22} aria-hidden="true" /><strong>{t(item.cause)}</strong></p>
                    <ul>
                      {#each item.actions as action (action)}<li>{t(action)}</li>{/each}
                    </ul>
                  </li>
                {/each}
              </ul>
            {/if}
            <h3>{t('advice.how_to_care')}</h3>
            <ul class="tips">
              {#each advice.tips as tip (tip.key)}<li>{t(tip.key, tip.params)}</li>{/each}
            </ul>
            <p class="muted small">{t('advice.general_note')} {t(`confidence.${species.care.confidence}`)}.</p>
          </div>
        {/if}
      </section>

      {#if suggested && interval && interval > 1}
        <section aria-labelledby="rhythm">
          <h2 id="rhythm">{t('rhythm.why', { days: interval })}</h2>
          <p>
            {t('rhythm.species', { days: suggested.base })}
            {#if plant.look.light && plant.look.light !== 'bright_indirect'}{t(`rhythm.light.${plant.look.light}`)}{/if}
            {#if suggested.size}{t(`rhythm.size.${suggested.size}`)}{/if}
            {#if interval !== suggested.days}{t('rhythm.own', { days: interval })}{/if}
          </p>
          {#if interval !== suggested.days}
            <button type="button" class="button secondary" onclick={() => acceptRhythm(null, suggested.days)}>{t('rhythm.back', { days: suggested.days })}</button>
          {:else if !plant.look.light || !plant.look.potDiameterCm}
            <p><a href="/plants/{plant.id}/look?tab=size">{t('rhythm.fill_in')}</a></p>
          {/if}
        </section>
      {/if}

      <section aria-labelledby="reminders">
        <h2 id="reminders">{t('reminders.title')}</h2>
        <div class="reminders">
          {#each REMINDER_KINDS.map((kind) => ({ kind, r: reminderOf(kind) })) as { kind, r } (kind)}
            <div class="reminder">
              <label class="toggle">
                <input type="checkbox" checked={!!r} onchange={(e) => toggleReminder(kind, e.currentTarget.checked)} />
                {t(`reminders.kind.${kind}`)}
              </label>
              {#if r}
                <label class="interval">
                  <span>{t('reminders.every')}</span>
                  <input type="number" inputmode="numeric" min="1" max="3650" step="1" bind:value={intervals[kind]}
                    onchange={() => changeInterval(kind)} />
                  <span>{t('reminders.days')}</span>
                </label>
                <span class="muted due">{dueText(r.nextDueAt)}</span>
              {/if}
            </div>
          {/each}
          <p class="muted small"><a href="/settings">{t('reminders.settings_link')}</a></p>
        </div>
      </section>

    </div>
    <div>
      <section aria-labelledby="history">
        <h2 id="history">{t('plants.history')}</h2>
        {#if past.length === 0}
          <p class="muted">{t('plants.history_empty')}</p>
        {:else}
          <ul class="history">
            {#each past as item (item.id)}
              <li>
                <span class="text"><strong>{item.what}</strong><span class="muted">{when(item.at)}</span>
                  {#if item.more}<span>{item.more}</span>{/if}</span>
                <button type="button" class="icon" onclick={item.remove}
                  aria-label={t('plants.delete_event', { event: item.what, date: when(item.at) })}>
                  <Trash2 size={20} aria-hidden="true" />
                </button>
              </li>
            {/each}
          </ul>
        {/if}
      </section>

      <section aria-labelledby="edit">
        <h2 id="edit">{t('plants.edit')}</h2>
        <form class="edit" onsubmit={save} oninput={() => (saved = false)}>
          <label>{t('plants.nickname')}<input bind:value={nickname} autocomplete="off" maxlength="80" /></label>
          <label>{t('plants.location')}<input bind:value={location} autocomplete="off" maxlength="80" /></label>
          <div class="actions">
            <button class="button" type="submit">{t('plants.save')}</button>
            {#if saved}<span role="status">{t('plants.saved')}</span>{/if}
          </div>
        </form>
      </section>

      <section class="danger">
        {#if confirmingRemove}
          <p role="alert">{t('plants.remove_confirm')}</p>
          <div class="actions">
            <button class="button warn" type="button" onclick={remove}>{t('plants.remove_yes')}</button>
            <button class="button secondary" type="button" onclick={() => (confirmingRemove = false)}>{t('plants.cancel')}</button>
          </div>
        {:else}
          <button class="button secondary" type="button" onclick={() => (confirmingRemove = true)}>
            <Trash2 size={20} aria-hidden="true" />{t('plants.remove')}
          </button>
        {/if}
      </section>
    </div>
  </div>
{/if}

<UndoToast message={toast.message} />

<style>
  .cols { display: grid; }
  .added { margin: 8px 0 14px; font-weight: 700; }
  .drawing { width: min(66%, 270px); margin: 0 auto 14px; }
  .next { margin: 20px 0 16px; }
  .next strong { display: block; font-size: 1.7rem; font-weight: 800; letter-spacing: -0.035em; line-height: 1.1; }
  .now .button { width: 100%; }
  .amount { margin: -8px 0 16px; }
  .now .secondary { margin-top: 10px; }
  .offer { margin-top: 24px; }
  .offer h2 { margin: 0 0 6px; font-size: 1.25rem; }
  .offer p { margin: 0 0 14px; }
  .look { margin: 6px 0 0; }
  .look a { display: inline-flex; align-items: center; min-height: var(--tap); font-weight: 600; }
  @media (min-width: 860px) {
    .cols { grid-template-columns: minmax(0, 1.3fr) minmax(0, 1fr); gap: 40px; align-items: end; }
    .now { align-self: center; padding: 10px 0 150px; }
    .now .button { width: auto; }
    .now .secondary { margin: 0 0 0 10px; }
    .next { margin: 34px 0 20px; }
    .next strong { font-size: 2.3rem; }
    .drawing { width: min(440px, 66svh); margin: 0 auto 16px; }
  }
  .else { margin-top: 32px; }
  .else h2 { font-size: 1.25rem; letter-spacing: -0.02em; margin-bottom: 12px; }
  .quick { display: flex; flex-wrap: wrap; gap: 8px; }
  .quick button {
    display: inline-flex; align-items: center; gap: 8px; min-height: var(--tap); padding: 0 16px; border: 2px solid var(--text); border-radius: var(--rjp-radius-md); background: none; color: inherit; font: inherit; font-weight: 600; cursor: pointer;
  }
  .quick button:hover { background: var(--floor); }

  .rest { display: grid; gap: 0 64px; }
  .rest > div { min-width: 0; }
  section { margin-top: 40px; }

  .advice h3 { margin: 24px 0 8px; }
  .advice ul { margin: 0; padding-left: 1.1rem; }
  .advice li + li { margin-top: 4px; }
  .advice .urgent { list-style: none; padding: 0; display: grid; gap: 10px; }
  .urgent > li { padding: 14px 16px; border-radius: var(--rjp-radius-sm); background: var(--surface); }
  .urgent > li ul { margin-top: 6px; padding-left: 3.1rem; }
  .status { display: flex; align-items: flex-start; gap: var(--rjp-spacing-sm); margin: 0; }
  .status :global(svg) { flex: none; margin-top: 2px; }
  .ok :global(svg) { color: var(--primary); }
  .warn-text { color: var(--warning); }
  .advice .small { margin: 16px 0 0; }

  .reminder { display: flex; flex-wrap: wrap; align-items: center; gap: 0 var(--rjp-spacing-md); padding: 8px 0; border-bottom: 1px solid var(--line); }
  .toggle { display: flex; align-items: center; gap: 12px; min-height: var(--tap); flex: 1 1 10rem; cursor: pointer; }
  .toggle input { width: 24px; height: 24px; margin: 0; accent-color: var(--primary); }
  .interval { display: flex; align-items: center; gap: 8px; }
  .interval input { width: 4.6rem; }
  .due { flex-basis: 100%; padding-left: 36px; font-size: 0.94rem; }

  .history { list-style: none; margin: 0; padding: 0; }
  .history li { display: flex; align-items: center; gap: var(--rjp-spacing-sm); padding: 8px 0; border-bottom: 1px solid var(--line); }
  .text { display: grid; flex: 1; min-width: 0; line-height: 1.35; }
  .icon {
    display: inline-flex; align-items: center; justify-content: center; width: var(--tap); height: var(--tap);
    border: 0; border-radius: var(--rjp-radius-sm); background: transparent; color: var(--muted); cursor: pointer;
  }
  .icon:hover { color: var(--warning); }

  .edit { display: grid; gap: var(--rjp-spacing-md); max-width: 480px; }
  .edit label { display: grid; gap: 6px; font-weight: 700; }
  .edit input, .interval input {
    min-height: 48px; padding: 0 12px; border: 2px solid var(--control); border-radius: var(--rjp-radius-sm);
    background: var(--surface); color: var(--text); font: inherit;
  }
  .actions { display: flex; flex-wrap: wrap; align-items: center; gap: var(--rjp-spacing-sm); }
  .warn { background: var(--warning); border-color: var(--warning); color: var(--bg); }

  @media (min-width: 860px) { .rest { grid-template-columns: 1fr 1fr; } }
</style>

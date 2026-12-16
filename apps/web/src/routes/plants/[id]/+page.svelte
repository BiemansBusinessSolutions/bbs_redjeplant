<script lang="ts">
  import { goto } from '$app/navigation';
  import { page } from '$app/state';
  import { ArrowLeft, Bug, CircleAlert, CircleCheck, Droplets, Move, Scissors, Shovel, Sprout, Trash2 } from '@lucide/svelte';
  import type { Component } from 'svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { getSpecies } from '#lib/plantdb/query.ts';
  import { buildAdvice } from '#lib/advice/advice.ts';
  import { asWritten, localToday } from '#lib/plants/format.ts';
  import SpeciesPhoto from '#lib/plants/SpeciesPhoto.svelte';
  import UserDbNotice from '#lib/plants/UserDbNotice.svelte';
  import { userDb } from '#lib/userdb/index.svelte.ts';
  import { REMINDER_KINDS, suggestInterval } from '#lib/pwa/reminders.ts';
  import type { CareEventRow, CareEventType, PlantRow, ReminderKind, ReminderRow } from '#lib/userdb/repo.ts';
  import { localTimestamp } from '#lib/userdb/time.ts';

  const QUICK: { type: CareEventType; icon: Component }[] = [
    { type: 'watered', icon: Droplets },
    { type: 'fertilised', icon: Sprout },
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
  let loadFailed = $state(false);

  $effect(() => {
    if (userDb.status !== 'ready') return;
    void userDb.revision;
    const plantId = id;
    let current = true;
    Promise.all([userDb.call('getPlant', plantId), userDb.call('listCareEvents', plantId), userDb.call('listReminders', plantId)]).then(
      ([p, e, r]) => {
        if (!current) return;
        plant = p ?? null;
        events = e;
        reminders = r;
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
  const name = $derived(
    plant?.nickname ?? species?.primaryName ?? (plant?.speciesId && !plantDb.db && !plantDb.error ? '…' : t('plants.unknown_species'))
  );
  const advice = $derived(species?.care ? buildAdvice(species.care, events, localToday()) : undefined);

  // The last quick log or deleted event, offered for undo for a few seconds; or a failed action.
  type Toast =
    | { kind: 'logged' | 'deleted'; eventId: string; type: CareEventType }
    | { kind: 'failed' };
  let toast = $state<Toast | undefined>(undefined);
  let toastTimer: ReturnType<typeof setTimeout> | undefined;

  function show(next: Toast): void {
    toast = next;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => (toast = undefined), 8000);
  }

  /** Runs a write; a failure shows the "that didn't work" toast instead of an unhandled rejection. */
  async function attempt(action: () => Promise<void>): Promise<void> {
    try {
      await action();
    } catch {
      show({ kind: 'failed' });
    }
  }

  const log = (type: CareEventType) =>
    attempt(async () => {
      const eventId = await userDb.call('logCare', id, type, localTimestamp());
      show({ kind: 'logged', eventId, type });
    });

  const deleteEvent = (e: CareEventRow) =>
    attempt(async () => {
      await userDb.call('deleteCareEvent', e.id);
      show({ kind: 'deleted', eventId: e.id, type: e.type });
    });

  function undo(): Promise<void> {
    const last = toast;
    if (!last || last.kind === 'failed') return Promise.resolve();
    toast = undefined;
    clearTimeout(toastTimer);
    return attempt(() => userDb.call(last.kind === 'logged' ? 'deleteCareEvent' : 'restoreCareEvent', last.eventId));
  }

  $effect(() => () => clearTimeout(toastTimer));

  const formatter = $derived(
    new Intl.DateTimeFormat(i18n.language === 'nl' ? 'nl-NL' : 'en-GB', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'UTC' })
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
  let intervals = $state<Partial<Record<ReminderKind, number>>>({});
  $effect(() => {
    for (const kind of REMINDER_KINDS) {
      const stored = reminderOf(kind)?.intervalDays;
      if (stored !== undefined) intervals[kind] = stored;
      else if (intervals[kind] === undefined) {
        const suggested = suggestInterval(kind, species?.care);
        if (suggested !== null) intervals[kind] = suggested;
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

  const dueFormatter = $derived(new Intl.DateTimeFormat(i18n.language === 'nl' ? 'nl-NL' : 'en-GB', { day: 'numeric', month: 'long', timeZone: 'UTC' }));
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

<a class="back" href="/"><ArrowLeft size={20} aria-hidden="true" />{t('plants.back')}</a>

{#if userDb.status !== 'ready'}
  <UserDbNotice />
{:else if loadFailed}
  <p class="card" role="alert">{t('userdb.error')}</p>
{:else if plant === undefined}
  <p class="muted" aria-live="polite">{t('userdb.loading')}</p>
{:else if plant === null}
  <p class="card">{t('plants.not_found')}</p>
{:else}
  {#if page.state.added}<p class="muted" role="status">{t('plants.added')}</p>{/if}
  <header>
    {#if species?.image}<SpeciesPhoto image={species.image} name={species.primaryName} compact />{/if}
    <h1>{name}</h1>
    {#if species}
      <p class="latin"><em>{species.scientificName}</em> · <a href="/species/{species.id}">{t('plants.species_link')}</a></p>
    {/if}
  </header>

  <section aria-labelledby="advice">
    <h2 id="advice">{t('advice.title')}</h2>
    {#if plant.speciesId && !plantDb.db && !plantDb.error}
      <p class="muted" aria-live="polite">{t('userdb.loading')}</p>
    {:else if !advice || !species?.care}
      <p class="card">{t('advice.no_profile')}</p>
    {:else}
      <div class="card advice">
        {#if advice.urgent.length === 0}
          <p class="status ok"><CircleCheck size={22} aria-hidden="true" />{t('advice.nothing_urgent')}</p>
        {:else}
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
        <p class="muted small">{t(`confidence.${species.care.confidence}`)}. {t('advice.general_note')}</p>
      </div>
    {/if}
  </section>

  <section aria-labelledby="log">
    <h2 id="log">{t('plants.log_title')}</h2>
    <div class="quick">
      {#each QUICK as q (q.type)}
        <button type="button" class="card" onclick={() => log(q.type)}>
          <q.icon size={24} aria-hidden="true" /><span>{t(`care_event.${q.type}`)}</span>
        </button>
      {/each}
    </div>
  </section>

  <section aria-labelledby="reminders">
    <h2 id="reminders">{t('reminders.title')}</h2>
    <div class="card reminders">
      {#each REMINDER_KINDS as kind (kind)}
        {@const r = reminderOf(kind)}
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

  <section aria-labelledby="history">
    <h2 id="history">{t('plants.history')}</h2>
    {#if events.length === 0}
      <p class="muted">{t('plants.history_empty')}</p>
    {:else}
      <ul class="history">
        {#each events as e (e.id)}
          <li>
            <span class="text"><strong>{t(`care_event.${e.type}`)}</strong><span class="muted">{when(e.occurredAt)}</span>
              {#if e.note}<span>{e.note}</span>{/if}</span>
            <button type="button" class="icon" onclick={() => deleteEvent(e)}
              aria-label={t('plants.delete_event', { event: t(`care_event.${e.type}`), date: when(e.occurredAt) })}>
              <Trash2 size={20} aria-hidden="true" />
            </button>
          </li>
        {/each}
      </ul>
    {/if}
  </section>

  <section aria-labelledby="edit">
    <h2 id="edit">{t('plants.edit')}</h2>
    <form class="card edit" onsubmit={save} oninput={() => (saved = false)}>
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

  {#if toast?.kind === 'failed'}
    <div class="toast" role="alert"><span>{t('plants.action_failed')}</span></div>
  {:else if toast}
    <div class="toast" role="status">
      <span>{t(toast.kind === 'logged' ? 'plants.logged' : 'plants.event_deleted', { event: t(`care_event.${toast.type}`) })}</span>
      <button type="button" onclick={undo}>{t('plants.undo')}</button>
    </div>
  {/if}
{/if}

<style>
  .back { display: inline-flex; align-items: center; gap: var(--rjp-spacing-xs); min-height: var(--tap); text-decoration: none; }
  h1 { margin-bottom: 0; }
  .latin { margin: 0; color: var(--muted); }
  .advice h3 { margin: var(--rjp-spacing-md) 0 var(--rjp-spacing-xs); font-size: 1rem; }
  .advice ul { margin: 0; padding-left: 1.25rem; }
  .advice .urgent { list-style: none; padding: 0; display: grid; gap: var(--rjp-spacing-sm); }
  .status { display: flex; align-items: flex-start; gap: var(--rjp-spacing-sm); margin: 0; }
  .status :global(svg) { flex: none; margin-top: 1px; }
  .ok :global(svg) { color: var(--primary); }
  .warn-text :global(svg) { color: var(--warning); }
  .small { font-size: 0.85rem; margin-bottom: 0; }
  .reminders { display: grid; gap: var(--rjp-spacing-sm); }
  .reminder { display: flex; flex-wrap: wrap; align-items: center; gap: var(--rjp-spacing-xs) var(--rjp-spacing-md); }
  .toggle { display: flex; flex-direction: row; align-items: center; gap: var(--rjp-spacing-sm); min-height: var(--tap); color: var(--text); font-size: 1rem; flex: 1 1 12rem; }
  .toggle input { width: 22px; height: 22px; min-height: 0; accent-color: var(--primary); }
  .interval { display: flex; flex-direction: row; align-items: center; gap: var(--rjp-spacing-xs); }
  .interval input { width: 5rem; }
  .due { flex-basis: 100%; font-size: 0.9rem; }
  .quick { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: var(--rjp-spacing-sm); }
  .quick button {
    display: grid; justify-items: center; gap: var(--rjp-spacing-xs); min-height: 72px; color: var(--text);
    font: inherit; font-size: 0.9rem; cursor: pointer; text-align: center;
  }
  .quick button :global(svg) { color: var(--primary); }
  .history { list-style: none; margin: 0; padding: 0; }
  .history li { display: flex; align-items: center; gap: var(--rjp-spacing-sm); padding: var(--rjp-spacing-sm) 0; border-bottom: 1px solid var(--line); }
  .text { display: grid; flex: 1; min-width: 0; }
  .icon {
    display: inline-flex; align-items: center; justify-content: center; width: var(--tap); height: var(--tap);
    border: 0; border-radius: var(--rjp-radius-md); background: transparent; color: var(--muted); cursor: pointer;
  }
  .edit { display: grid; gap: var(--rjp-spacing-md); }
  label { display: grid; gap: var(--rjp-spacing-xs); color: var(--muted); font-size: 0.9rem; }
  input {
    min-height: var(--tap); padding: 0 var(--rjp-spacing-sm); border: 1px solid var(--line); border-radius: var(--rjp-radius-md);
    background: var(--bg); color: var(--text); font: inherit; font-size: 1rem;
  }
  .actions { display: flex; flex-wrap: wrap; align-items: center; gap: var(--rjp-spacing-sm); }
  .danger { margin-top: var(--rjp-spacing-xl); }
  .secondary { background: transparent; color: var(--text); border: 1px solid var(--line); }
  .warn { background: var(--warning); color: var(--on-primary); }
  .toast {
    position: fixed; left: 50%; bottom: 88px; transform: translateX(-50%); width: min(92vw, 480px);
    display: flex; align-items: center; justify-content: space-between; gap: var(--rjp-spacing-md);
    padding: var(--rjp-spacing-sm) var(--rjp-spacing-md); border-radius: var(--rjp-radius-md);
    background: var(--text); color: var(--bg); box-shadow: 0 4px 16px rgb(0 0 0 / 0.25);
  }
  .toast button {
    min-height: var(--tap); padding: 0 var(--rjp-spacing-sm); border: 0; background: transparent;
    color: inherit; font: inherit; font-weight: 700; text-decoration: underline; cursor: pointer;
  }
  @media (min-width: 760px) { .toast { bottom: var(--rjp-spacing-lg); } }
</style>

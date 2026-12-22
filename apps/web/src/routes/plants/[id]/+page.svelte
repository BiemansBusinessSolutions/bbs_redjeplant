<script lang="ts">
  import { goto } from '$app/navigation';
  import { page } from '$app/state';
  import { ArrowLeft, Bug, CircleAlert, CircleCheck, Droplet, FlaskConical, Move, Scissors, Shovel, Trash2 } from '@lucide/svelte';
  import type { Component } from 'svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { getSpecies } from '#lib/plantdb/query.ts';
  import { buildAdvice } from '#lib/advice/advice.ts';
  import { asWritten, daysAgo, localToday } from '#lib/plants/format.ts';
  import SpeciesPhoto from '#lib/plants/SpeciesPhoto.svelte';
  import UserDbNotice from '#lib/plants/UserDbNotice.svelte';
  import { Toast } from '#lib/ui/toast.svelte.ts';
  import UndoToast from '#lib/ui/UndoToast.svelte';
  import { userDb } from '#lib/userdb/index.svelte.ts';
  import { REMINDER_KINDS, suggestInterval } from '#lib/pwa/reminders.ts';
  import type { CareEventRow, CareEventType, PlantRow, ReminderKind, ReminderRow } from '#lib/userdb/repo.ts';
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

  const watered = $derived.by(() => {
    const last = events.find((e) => e.type === 'watered');
    if (!last) return t('plants.never_watered');
    const days = daysAgo(last.occurredAt, localToday());
    return days <= 0 ? t('plants.watered_today') : days === 1 ? t('plants.watered_yesterday') : t('plants.watered_days_ago', { days });
  });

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

  const log = (type: CareEventType) =>
    attempt(async () => {
      const eventId = await userDb.call('logCare', id, type, localTimestamp());
      toast.show({ text: t('plants.logged', { event: t(`care_event.${type}`).toLowerCase() }), undo: () => void undo('deleteCareEvent', eventId) });
    });

  const deleteEvent = (e: CareEventRow) =>
    attempt(async () => {
      await userDb.call('deleteCareEvent', e.id);
      toast.show({ text: t('plants.event_deleted', { event: t(`care_event.${e.type}`).toLowerCase() }), undo: () => void undo('restoreCareEvent', e.id) });
    });

  function undo(method: 'deleteCareEvent' | 'restoreCareEvent', eventId: string): Promise<void> {
    toast.clear();
    return attempt(() => userDb.call(method, eventId));
  }

  $effect(() => () => toast.clear());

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
  // What a reminder asks for today belongs in the advice, or the page would say there is nothing to do.
  const due = $derived(reminders.filter((r) => r.nextDueAt <= localToday()));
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
  <div class="sign bleed light-{species?.care?.light ?? 'none'}">
    <a class="back" href="/"><ArrowLeft size={20} aria-hidden="true" />{t('plants.back')}</a>
    <h1 class={{ long: name.length > 30 }}>{name}</h1>
    <div class="cols">
      <div class="needs">
        {#if page.state.added}<p class="added" role="status">{t('plants.added')}</p>{/if}
        {#if species}
          <p class="latin"><em>{species.scientificName}</em>{#if plant.location}, {plant.location}{/if}<br /><a href="/species/{species.id}">{t('plants.species_link')}</a></p>
        {/if}
        <p class="since">{watered}</p>
        <button type="button" class="button big" onclick={() => log('watered')}><Droplet size={26} fill="currentColor" aria-hidden="true" />{t('plants.water_now')}</button>
        <h2 class="other">{t('plants.log_other')}</h2>
        <div class="quick">
          {#each QUICK as q (q.type)}
            <button type="button" onclick={() => log(q.type)}><q.icon size={20} aria-hidden="true" />{t(`care_event.${q.type}`)}</button>
          {/each}
        </div>
      </div>
      {#if species?.image}<div class="photo"><SpeciesPhoto image={species.image} name={species.primaryName} compact /></div>{/if}
    </div>
  </div>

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
            {#each due as r (r.id)}
              <p class="status warn-text"><CircleAlert size={22} aria-hidden="true" /><strong>{t(`reminders.task.${r.kind}`)}</strong></p>
            {/each}
            {#if advice.urgent.length === 0 && due.length === 0}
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

      <section aria-labelledby="reminders">
        <h2 id="reminders">{t('reminders.title')}</h2>
        <div class="reminders">
          {#each REMINDER_KINDS as kind (kind)}
            {const r = $derived(reminderOf(kind))}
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
  .added { margin: 0 0 12px; font-size: 1.2rem; font-weight: 800; }
  .since { margin: 0; font-family: var(--display); font-weight: 800; font-size: clamp(1.9rem, 1.5rem + 1.2vw, 2.6rem); line-height: 1; }
  .sign .big { margin-top: 12px; }
  .other { margin: 28px 0 4px; font-size: 1.4rem; }
  .quick { display: flex; flex-wrap: wrap; gap: 0 22px; }
  .quick button {
    display: inline-flex; align-items: center; gap: 7px; min-height: var(--tap); padding: 0; border: 0; background: none; color: inherit; font: inherit; font-size: 1.04rem; cursor: pointer;
    text-decoration: underline; text-decoration-color: color-mix(in srgb, currentColor 45%, transparent); text-underline-offset: 5px;
  }
  .quick button:hover { text-decoration-color: currentColor; }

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

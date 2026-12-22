<script lang="ts">
  import { Check, CircleAlert, Droplet, Plus } from '@lucide/svelte';
  import type { CareEventType } from '@rjp/care-engine';
  import { buildAdvice } from '#lib/advice/advice.ts';
  import InstallHint from '#lib/pwa/InstallHint.svelte';
  import { dueReminders } from '#lib/pwa/reminders.ts';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { getSpecies } from '#lib/plantdb/query.ts';
  import { daysAgo, localToday } from '#lib/plants/format.ts';
  import SpeciesThumb from '#lib/plants/SpeciesThumb.svelte';
  import UserDbNotice from '#lib/plants/UserDbNotice.svelte';
  import Finder from '#lib/search/Finder.svelte';
  import { Toast } from '#lib/ui/toast.svelte.ts';
  import UndoToast from '#lib/ui/UndoToast.svelte';
  import { userDb } from '#lib/userdb/index.svelte.ts';
  import type { PlantRow, ReminderKind, ReminderRow } from '#lib/userdb/repo.ts';
  import { localTimestamp } from '#lib/userdb/time.ts';

  let plants = $state.raw<PlantRow[] | undefined>(undefined);
  let reminders = $state.raw<ReminderRow[]>([]);
  let loadFailed = $state(false);

  // Whether this device had plants last time. Without it, a first visit can show the start screen at once instead
  // of waiting for the user DB. Only a hint: the user DB decides.
  const HAD_PLANTS = 'rjp.hadPlants';
  const hadPlants = localStorage.getItem(HAD_PLANTS) === '1';
  $effect(() => {
    if (plants) localStorage.setItem(HAD_PLANTS, plants.length ? '1' : '0');
  });

  $effect(() => {
    if (userDb.status !== 'ready') return;
    void userDb.revision;
    let current = true;
    Promise.all([userDb.call('listPlants'), userDb.call('listReminders')]).then(
      ([rows, due]) => {
        if (!current) return;
        plants = rows;
        reminders = due;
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

  // Species names come from the plant DB; only load it when there is something to name.
  $effect(() => {
    if (plants?.some((p) => p.speciesId)) void plantDb.load().catch(() => {});
  });

  const t = $derived(i18n.t);
  const today = localToday();

  const cards = $derived(
    (plants ?? []).map((p) => {
      const species = p.speciesId && plantDb.db ? getSpecies(plantDb.db, p.speciesId, i18n.language) : undefined;
      const days = p.lastWateredAt ? daysAgo(p.lastWateredAt, today) : null;
      // The latest event of each kind is all the care engine looks at.
      const latest: [CareEventType, string | null][] = [['watered', p.lastWateredAt], ['fertilised', p.lastFertilisedAt], ['repotted', p.lastRepottedAt]];
      const events = latest.flatMap(([type, occurredAt]) => (occurredAt ? [{ type, occurredAt }] : []));
      const attention = species?.care ? buildAdvice(species.care, events, today).urgent.length > 0 : false;
      return {
        id: p.id,
        light: species?.care?.light,
        // While the plant DB loads, a species name is coming: don't flash "unknown plant".
        name: p.nickname ?? species?.primaryName ?? (p.speciesId && !plantDb.db && !plantDb.error ? '…' : t('plants.unknown_species')),
        latin: species?.scientificName,
        thumb: species?.image?.thumb,
        attention,
        wateredToday: days !== null && days <= 0,
        watered:
          days === null ? t('plants.never_watered')
          : days <= 0 ? t('plants.watered_today')
          : days === 1 ? t('plants.watered_yesterday')
          : t('plants.watered_days_ago', { days })
      };
    })
  );

  // Plants that want the same light stand together, so the colours of the bench do too.
  const LIGHT = ['full_sun', 'bright_indirect', 'partial_shade', 'shade', undefined];
  const bench = $derived(cards.toSorted((a, b) => LIGHT.indexOf(a.light) - LIGHT.indexOf(b.light)));

  const dueToday = $derived(
    dueReminders(reminders, today).map((r) => ({
      ...r,
      name: cards.find((c) => c.id === r.plantId)?.name ?? t('plants.unknown_species'),
      overdue: r.nextDueAt < today
    }))
  );

  const welcome = $derived(
    plants ? plants.length === 0 : userDb.status === 'unsupported' || (!hadPlants && (userDb.status === 'idle' || userDb.status === 'loading' || (userDb.status === 'ready' && !loadFailed)))
  );

  const toast = new Toast();
  const DONE: Record<ReminderKind, CareEventType> = { water: 'watered', fertilise: 'fertilised', repot: 'repotted' };

  async function log(plantId: string, name: string, type: CareEventType): Promise<void> {
    try {
      const eventId = await userDb.call('logCare', plantId, type, localTimestamp());
      toast.show({ text: t('plants.logged_for', { name, event: t(`care_event.${type}`).toLowerCase() }), undo: () => void undo(eventId) });
    } catch {
      toast.show({ text: t('plants.action_failed') });
    }
  }

  async function undo(eventId: string): Promise<void> {
    toast.clear();
    try {
      await userDb.call('deleteCareEvent', eventId);
    } catch {
      toast.show({ text: t('plants.action_failed') });
    }
  }
</script>

<svelte:head><title>{t(welcome ? 'finder.title' : 'plants.title')} · {t('app.name')}</title></svelte:head>

{#if welcome}
  <Finder />
  {#if userDb.status === 'unsupported'}<div class="notice"><UserDbNotice /></div>{/if}
{:else}
  <header>
    <h1>{t('plants.title')}</h1>
    {#if cards.length > 0}
      <a class="button secondary" href="/search"><Plus size={20} aria-hidden="true" />{t('plants.add_another')}</a>
    {/if}
  </header>

  {#if userDb.status !== 'ready'}
    <UserDbNotice />
  {:else if loadFailed}
    <p class="card" role="alert">{t('userdb.error')}</p>
  {:else if plants === undefined}
    <p class="muted" aria-live="polite">{t('userdb.loading')}</p>
  {:else}
    {#if dueToday.length > 0}
      <section class="today" aria-labelledby="today">
        <h2 id="today">{t('reminders.today')}</h2>
        <ul>
          {#each dueToday as r (r.id)}
            <li>
              <a href="/plants/{r.plantId}">
                <strong>{t(`reminders.task.${r.kind}`)}</strong>
                <span>{r.name}{#if r.overdue}, {t('reminders.overdue')}{/if}</span>
              </a>
              <button class="button" type="button" onclick={() => log(r.plantId, r.name, DONE[r.kind])}
                aria-label={t('reminders.done_for', { task: t(`reminders.task.${r.kind}`), name: r.name })}>
                <Check size={20} aria-hidden="true" />{t('reminders.done')}
              </button>
            </li>
          {/each}
        </ul>
      </section>
    {/if}
    <ul class="plants">
      {#each bench as card (card.id)}
        <li class={card.light ? `light-${card.light}` : undefined}>
          <div class="label">
            <a href="/plants/{card.id}">
              <SpeciesThumb src={card.thumb} />
              <span class="text">
                <strong>{card.name}</strong>
                {#if card.latin}<em>{card.latin}</em>{/if}
                {#if !card.wateredToday}<span class="watered">{card.watered}</span>{/if}
                {#if card.attention}<span class="attention"><CircleAlert size={18} aria-hidden="true" />{t('advice.needs_attention')}</span>{/if}
              </span>
            </a>
            {#if card.wateredToday}
              <!-- Still a button, so keyboard focus stays put after logging. A second time can be logged on the plant's page. -->
              <button type="button" class="done" aria-disabled="true"><Check size={20} aria-hidden="true" />{t('plants.watered_today_short')}</button>
            {:else}
              <button type="button" onclick={() => log(card.id, card.name, 'watered')} aria-label={t('plants.water_now_for', { name: card.name })}>
                <Droplet size={18} fill="currentColor" aria-hidden="true" />{t('plants.water_now')}
              </button>
            {/if}
          </div>
        </li>
      {/each}
    </ul>
    <InstallHint />
  {/if}
{/if}

<UndoToast message={toast.message} />

<style>
  header { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 8px 24px; margin-bottom: 24px; }
  header h1 { margin: 0; }
  .notice { margin-top: 32px; }

  .today { margin-bottom: 32px; padding: 20px 20px 8px; border-radius: var(--rjp-radius-sm); background: var(--brand); color: var(--on-brand); }
  .today h2 { margin-bottom: 8px; }
  .today ul { list-style: none; margin: 0; padding: 0; }
  .today li { display: flex; align-items: center; gap: 16px; padding: 10px 0; border-top: 1px solid color-mix(in srgb, var(--on-brand) 25%, transparent); }
  .today a { flex: 1; min-width: 0; display: grid; align-content: center; min-height: var(--tap); color: inherit; text-decoration: none; line-height: 1.25; }
  .today a:hover strong { text-decoration: underline; }
  .today .button { background: var(--on-brand); border-color: var(--on-brand); color: var(--brand); padding: 0 16px; }
  .today :focus-visible { outline-color: var(--on-brand); }

  /* One bench: every plant stands on the colour of the light it wants, all in the same strip of soil. */
  .plants { list-style: none; margin: 0 calc(-1 * var(--gutter)); padding: 0; display: grid; grid-template-columns: repeat(auto-fill, minmax(max(160px, 24%), 1fr)); overflow: clip; }
  .plants li { position: relative; display: flex; padding: 16px 8px 56px; }
  .plants li::before { content: ''; position: absolute; left: 50%; bottom: 0; width: 34px; height: 56px; margin-left: -17px; background: var(--stake); clip-path: polygon(0 0, 100% 0, 66% 100%, 34% 100%); }
  .plants li::after { content: ''; position: absolute; left: 0; right: 0; bottom: 0; height: 20px; background: var(--soil); }
  /* The last plant's ground runs on to the end of the row. */
  .plants li:last-child { border-image: linear-gradient(var(--ground, transparent) 0 0) fill 0 / 0 / 0 100vw 0 0; }
  .plants li:last-child::after { right: -100vw; }
  @media (min-width: 760px) { .plants { margin: 0; } .plants li { padding-inline: 14px; } }
  .label { position: relative; flex: 1; min-width: 0; display: flex; flex-direction: column; border-radius: var(--rjp-radius-sm); background: var(--surface); overflow: hidden; }
  .label a { flex: 1; color: var(--text); text-decoration: none; }
  .text { display: grid; grid-template-columns: minmax(0, 1fr); padding: 12px; }
  .text strong { font-family: var(--display); font-weight: 800; font-size: 1.7rem; line-height: 0.98; overflow-wrap: break-word; hyphens: auto; display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 3; line-clamp: 3; overflow: hidden; }
  .label a:hover strong { text-decoration: underline; text-decoration-thickness: 2px; text-underline-offset: 3px; }
  .text em { margin-top: 3px; color: var(--muted); font-size: 0.88rem; line-height: 1.25; }
  .watered { margin-top: 10px; font-size: 0.94rem; line-height: 1.3; }
  .attention { display: flex; gap: 6px; margin-top: 6px; color: var(--warning); font-size: 0.94rem; font-weight: 700; line-height: 1.3; }
  .attention :global(svg) { flex: none; }
  .label button {
    display: flex; align-items: center; justify-content: center; gap: 6px; min-height: 48px; margin: 0 8px 8px; padding: 0 4px; border: 0; border-radius: 4px;
    background: var(--primary); color: var(--on-primary); font-family: var(--display); font-size: 1.2rem; font-weight: 700; line-height: 1; white-space: nowrap; cursor: pointer;
  }
  .label button:not(.done):hover { background: color-mix(in srgb, var(--primary) 86%, var(--text)); }
  .label button :global(svg) { flex: none; }
  .label button.done { background: color-mix(in srgb, var(--primary) 14%, transparent); color: var(--primary); cursor: default; }
  @media (max-width: 480px) { header .button { padding: 0 12px 0 8px; } header { gap: 8px; } header h1 { font-size: 2.5rem; } }
  @media (max-width: 370px) { .label button { gap: 4px; padding-inline: 4px; font-size: 1.05rem; } }
</style>

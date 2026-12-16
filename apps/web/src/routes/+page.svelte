<script lang="ts">
  import { Bell, ChevronRight, CircleAlert, Droplets, Sprout } from '@lucide/svelte';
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
  import { userDb } from '#lib/userdb/index.svelte.ts';
  import type { PlantRow, ReminderRow } from '#lib/userdb/repo.ts';

  let plants = $state.raw<PlantRow[] | undefined>(undefined);
  let reminders = $state.raw<ReminderRow[]>([]);
  let loadFailed = $state(false);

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
        // While the plant DB loads, a species name is coming: don't flash "unknown plant".
        name: p.nickname ?? species?.primaryName ?? (p.speciesId && !plantDb.db && !plantDb.error ? '…' : t('plants.unknown_species')),
        latin: species?.scientificName,
        thumb: species?.image?.thumb,
        attention,
        watered:
          days === null ? t('plants.never_watered')
          : days <= 0 ? t('plants.watered_today')
          : days === 1 ? t('plants.watered_yesterday')
          : t('plants.watered_days_ago', { days })
      };
    })
  );

  const dueToday = $derived(
    dueReminders(reminders, today).map((r) => ({
      ...r,
      name: cards.find((c) => c.id === r.plantId)?.name ?? t('plants.unknown_species'),
      overdue: r.nextDueAt < today
    }))
  );
</script>

<svelte:head><title>{t('plants.title')} · {t('app.name')}</title></svelte:head>

<h1>{t('plants.title')}</h1>

{#if userDb.status !== 'ready'}
  <UserDbNotice />
{:else if loadFailed}
  <p class="card" role="alert">{t('userdb.error')}</p>
{:else if plants === undefined}
  <p class="muted" aria-live="polite">{t('userdb.loading')}</p>
{:else if cards.length === 0}
  <section class="card empty">
    <Sprout size={48} aria-hidden="true" />
    <h2>{t('plants.empty.title')}</h2>
    <p class="muted">{t('plants.empty.body')}</p>
    <a class="button" href="/search">{t('plants.empty.action')}</a>
  </section>
{:else}
  <InstallHint />
  {#if dueToday.length > 0}
    <section class="card today" aria-labelledby="today">
      <h2 id="today"><Bell size={20} aria-hidden="true" />{t('reminders.today')}</h2>
      <ul>
        {#each dueToday as r (r.id)}
          <li>
            <a href="/plants/{r.plantId}">
              <span><strong>{t(`reminders.task.${r.kind}`)}</strong> · {r.name}</span>
              {#if r.overdue}<span class="overdue">{t('reminders.overdue')}</span>{/if}
            </a>
          </li>
        {/each}
      </ul>
    </section>
  {/if}
  <ul class="plants">
    {#each cards as card (card.id)}
      <li>
        <a class="card" href="/plants/{card.id}">
          <SpeciesThumb src={card.thumb} size={64} />
          <span class="text">
            <strong>{card.name}</strong>
            {#if card.latin}<em>{card.latin}</em>{/if}
            <span class="watered"><Droplets size={16} aria-hidden="true" />{card.watered}</span>
            {#if card.attention}<span class="attention"><CircleAlert size={16} aria-hidden="true" />{t('advice.needs_attention')}</span>{/if}
          </span>
          <ChevronRight aria-hidden="true" />
        </a>
      </li>
    {/each}
  </ul>
{/if}

<style>
  .today { margin-bottom: var(--rjp-spacing-md); }
  .today h2 { display: flex; align-items: center; gap: var(--rjp-spacing-sm); margin: 0 0 var(--rjp-spacing-xs); font-size: 1.1rem; }
  .today h2 :global(svg) { color: var(--primary); }
  .today ul { list-style: none; margin: 0; padding: 0; }
  .today a { display: flex; align-items: center; justify-content: space-between; gap: var(--rjp-spacing-sm); min-height: var(--tap); color: var(--text); }
  .overdue { color: var(--muted); font-size: 0.85rem; white-space: nowrap; }
  .empty { text-align: center; padding: var(--rjp-spacing-xl) var(--rjp-spacing-lg); color: var(--primary); }
  .empty h2, .empty p { color: var(--text); }
  .empty p { color: var(--muted); }
  .plants { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--rjp-spacing-sm); }
  .plants a { display: flex; align-items: center; gap: var(--rjp-spacing-md); min-height: var(--tap); color: var(--text); text-decoration: none; }
  .plants a > :global(svg) { color: var(--muted); flex: none; }
  .text { display: grid; flex: 1; min-width: 0; }
  .text em { color: var(--muted); }
  .watered { display: inline-flex; align-items: center; gap: var(--rjp-spacing-xs); color: var(--muted); font-size: 0.9rem; }
  .watered :global(svg) { color: var(--primary); }
  .attention { display: inline-flex; align-items: center; gap: var(--rjp-spacing-xs); font-size: 0.9rem; font-weight: 700; }
  .attention :global(svg) { color: var(--warning); }
</style>

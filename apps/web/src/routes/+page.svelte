<script lang="ts">
  import { flip } from 'svelte/animate';
  import { CircleAlert } from '@lucide/svelte';
  import type { CareEventType } from '@rjp/care-engine';
  import { followUp } from '#lib/check/history.ts';
  import { buildAdvice } from '#lib/advice/advice.ts';
  import InstallHint from '#lib/pwa/InstallHint.svelte';
  import { dueReminders } from '#lib/pwa/reminders.ts';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { getSpecies } from '#lib/plantdb/query.ts';
  import { ACTS, type Act } from '#lib/draw/life.ts';
  import type { Done } from '#lib/draw/playing.svelte.ts';
  import MyPlant from '#lib/plants/MyPlant.svelte';
  import { daysAgo, localToday } from '#lib/plants/format.ts';
  import { thirst, thirstText } from '#lib/plants/thirst.ts';
  import UserDbNotice from '#lib/plants/UserDbNotice.svelte';
  import Finder from '#lib/search/Finder.svelte';
  import ActionIcon from '#lib/ui/ActionIcon.svelte';
  import IconButton from '#lib/ui/IconButton.svelte';
  import { Toast } from '#lib/ui/toast.svelte.ts';
  import UndoToast from '#lib/ui/UndoToast.svelte';
  import { sync } from '#lib/sync/index.svelte.ts';
  import { userDb } from '#lib/userdb/index.svelte.ts';
  import type { CheckRow, PlantRow, ReminderKind, ReminderRow } from '#lib/userdb/repo.ts';
  import { localTimestamp } from '#lib/userdb/time.ts';

  let plants = $state.raw<PlantRow[] | undefined>(undefined);
  let reminders = $state.raw<ReminderRow[]>([]);
  let checks = $state.raw<CheckRow[]>([]);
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
    Promise.all([userDb.call('listPlants'), userDb.call('listReminders'), userDb.call('listChecks')]).then(
      ([rows, due, found]) => {
        if (!current) return;
        plants = rows;
        reminders = due;
        checks = found;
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
      const need = thirst(p, species?.care, reminders.find((r) => r.plantId === p.id && r.kind === 'water'), today);
      const attention = species?.care ? buildAdvice(species.care, events, today, undefined, need.days !== null && need.days > 0).urgent.length > 0 : false;
      return {
        id: p.id,
        species: species?.scientificName ?? '',
        look: p.look,
        photoId: p.photoId,
        need,
        next: thirstText(need),
        // While the plant DB loads, a species name is coming: don't flash "unknown plant".
        name: p.nickname ?? species?.primaryName ?? (p.speciesId && !plantDb.db && !plantDb.error ? '…' : t('plants.unknown_species')),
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

  // Whatever wants water first stands in front; without a rhythm it goes to the back.
  const shelf = $derived(cards.toSorted((a, b) => (a.need.days ?? 9999) - (b.need.days ?? 9999)));

  // Water is not in this list: the plants show it themselves.
  const dueToday = $derived(
    dueReminders(reminders, today).filter((r) => r.kind !== 'water').map((r) => ({
      ...r,
      name: cards.find((c) => c.id === r.plantId)?.name ?? t('plants.unknown_species'),
      overdue: r.nextDueAt < today
    }))
  );

  // Two weeks after a plant check, the plant's page asks how it went.
  const toAsk = $derived(plantDb.db ? cards.filter((c) => c.species && followUp(checks.filter((k) => k.plantId === c.id), today)) : []);

  const welcome = $derived(
    plants ? plants.length === 0 : userDb.status === 'unsupported' || (!hadPlants && (userDb.status === 'idle' || userDb.status === 'loading' || (userDb.status === 'ready' && !loadFailed)))
  );

  const still = matchMedia('(prefers-reduced-motion: reduce)').matches;
  const toast = new Toast();
  const DONE: Record<ReminderKind, CareEventType> = { water: 'watered', fertilise: 'fertilised', repot: 'repotted' };

  /** What each drawing shows: the plant gets water, food, a new pot. */
  let done = $state.raw<Record<string, Done>>({});
  const stop = (plantId: string) => {
    const { [plantId]: _, ...others } = done;
    done = others;
  };

  async function log(plantId: string, name: string, type: CareEventType): Promise<void> {
    const { [plantId]: _, ...others } = done;
    done = type in ACTS ? { ...others, [plantId]: { kind: type as Act } } : others;
    try {
      const eventId = await userDb.call('logCare', plantId, type, localTimestamp());
      toast.show({ text: t('plants.logged_for', { name, event: i18n.inSentence(`care_event.${type}`) }), undo: () => { stop(plantId); void undo(eventId); } });
    } catch {
      stop(plantId);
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
      <IconButton href="/search" icon="add" label={t('plants.add_another')} />
    {/if}
  </header>

  {#if userDb.status !== 'ready'}
    <UserDbNotice />
  {:else if loadFailed}
    <p class="card" role="alert">{t('userdb.error')}</p>
  {:else if plants === undefined}
    <p class="muted" aria-live="polite">{t('userdb.loading')}</p>
  {:else}
    {#if sync.attention}
      <div class="card attend" role="status"><p>{t(`sync.notice_${sync.attention}`)}</p><a class="button secondary" href="/sync">{t('sync.notice_link')}</a></div>
    {/if}
    {#if dueToday.length > 0 || toAsk.length > 0}
      <section class="today" aria-labelledby="today">
        <h2 id="today">{t('reminders.today')}</h2>
        <ul>
          {#each dueToday as r (r.id)}
            <li>
              <a href="/plants/{r.plantId}">
                <strong>{t(`reminders.task.${r.kind}`)}</strong>
                <span>{r.name}{#if r.overdue}, {t('reminders.overdue')}{/if}</span>
              </a>
              <IconButton look="main" icon="check" label={t('reminders.done_for', { task: t(`reminders.task.${r.kind}`), name: r.name })}
                onclick={() => log(r.plantId, r.name, DONE[r.kind])} />
            </li>
          {/each}
          {#each toAsk as c (c.id)}
            <li><a href="/plants/{c.id}#how"><strong>{t('check.follow_up')}</strong><span>{c.name}</span></a></li>
          {/each}
        </ul>
      </section>
    {/if}
    <ul class="plants">
      {#each shelf as card (card.id)}
        <li animate:flip={{ duration: still ? 0 : 500, delay: still ? 0 : Object.keys(done).length ? ACTS.watered + 200 : 900 }}>
          <a href="/plants/{card.id}">
            <MyPlant id={card.id} species={card.species} look={card.look} photoId={card.photoId} droop={card.need.droop} act={done[card.id]} />
            <span class="caption">
              <strong>{card.name}</strong>
              <span>{card.next ? t(card.next.key, card.next.params) : card.watered}</span>
              {#if card.attention && card.need.droop === 0}<span class="attention"><CircleAlert size={18} aria-hidden="true" />{t('advice.needs_attention')}</span>{/if}
            </span>
          </a>
          <div class="act">
            {#if card.wateredToday}
              <!-- Still a button, so keyboard focus stays put after logging. A second time can be logged on the plant's page. -->
              <button type="button" class="done" aria-disabled="true" aria-label={t('plants.watered_today_short')} title={t('plants.watered_today_short')}><ActionIcon name="check" /></button>
            {:else}
              <button type="button" class={{ due: card.need.droop > 0 }} onclick={() => log(card.id, card.name, 'watered')} aria-label={t('plants.water_now_for', { name: card.name })} title={t('plants.water_now')}><ActionIcon name="water" size={32} /></button>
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

  .today { margin-bottom: 20px; padding: 20px 22px 8px; border-radius: var(--rjp-radius-lg); background: var(--surface); }
  .today h2 { margin-bottom: 8px; font-size: 1.5rem; }
  .today ul { list-style: none; margin: 0; padding: 0; }
  .today li { display: flex; align-items: center; gap: 16px; padding: 10px 0; border-top: 1px solid var(--line); }
  .today a { flex: 1; min-width: 0; display: grid; align-content: center; min-height: var(--tap); color: inherit; text-decoration: none; line-height: 1.25; }
  .today a:hover strong { text-decoration: underline; }
  .attend { display: flex; flex-wrap: wrap; align-items: center; gap: 12px 20px; margin-bottom: 20px; }
  .attend p { flex: 1 1 14rem; margin: 0; }

  /* The plants stand on one dark shelf that runs from edge to edge; a new row is a new shelf. */
  .plants { list-style: none; margin: 0 calc(50% - 50vw); padding: 0; display: grid; grid-template-columns: repeat(auto-fit, minmax(max(160px, 19%), 1fr)); overflow: clip; }
  .plants li { position: relative; min-width: 0; display: flex; flex-direction: column; }
  .plants a { flex: 1; display: flex; flex-direction: column; justify-content: flex-end; color: var(--on-shelf); text-decoration: none; }
  .plants :global(:is(svg[viewBox='0 0 300 400'], .plant-photo)) { position: relative; z-index: 1; width: min(86%, 230px); margin: 18px auto -14px; color: var(--text); }
  /* The watering can comes in front of the neighbours. */
  .plants li:has(:global(.acting)) { z-index: 2; }
  .caption, .act { position: relative; background: var(--shelf); text-align: center; }
  .caption { flex: 1; display: block; padding: 24px 8px 0; line-height: 1.25; }
  .act { padding: 12px 8px 30px; min-height: 90px; }
  /* The last shelf runs on past its last plant. */
  .plants li:last-child :is(.caption, .act) { box-shadow: 100vw 0 var(--shelf); }
  .caption strong { display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 3; line-clamp: 3; overflow: hidden; font-size: 1.16rem; letter-spacing: -0.02em; overflow-wrap: break-word; hyphens: auto; }
  .plants a:hover strong { text-decoration: underline; text-underline-offset: 3px; }
  .attention { display: flex; justify-content: center; gap: 6px; color: var(--accent); }
  .act button {
    display: inline-flex; align-items: center; justify-content: center; min-width: 76px; min-height: 50px; border: 2px solid color-mix(in srgb, var(--on-shelf) 55%, transparent); border-radius: var(--rjp-radius-md);
    background: none; color: var(--on-shelf); cursor: pointer;
  }
  .act button:not(.done):hover { border-color: var(--on-shelf); }
  .act .due { border-color: var(--accent); background: var(--accent); color: var(--on-accent); }
  .act .done { border-color: transparent; cursor: default; }
  .act :focus-visible, .plants a:focus-visible { outline-color: var(--accent); }
  @media (max-width: 480px) { header h1 { font-size: 2.5rem; } }
</style>

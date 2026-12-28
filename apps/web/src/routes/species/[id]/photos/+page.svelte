<script lang="ts">
  // The photos of one plant, best liked first. The order is made when the page opens and stays while people vote.
  import { page } from '$app/state';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { getSpecies, type SpeciesImage } from '#lib/plantdb/query.ts';
  import PhotoCredit from '#lib/plants/PhotoCredit.svelte';
  import { byScore, intoColumns, Votes, type Vote } from '#lib/plants/votes.ts';
  import ActionIcon from '#lib/ui/ActionIcon.svelte';
  import { backTo } from '#lib/ui/back.svelte.ts';
  import IconButton from '#lib/ui/IconButton.svelte';

  $effect(() => {
    void plantDb.load().catch(() => {});
  });

  const t = $derived(i18n.t);
  const species = $derived(plantDb.db ? getSpecies(plantDb.db, page.params.id ?? '', i18n.language) : undefined);
  const votes = new Votes(localStorage);
  let scores = $state.raw<Record<string, number>>();
  $effect(() => {
    const id = page.params.id ?? '';
    scores = undefined;
    let gone = false;
    void votes.scores(id).then((s) => {
      if (!gone) scores = s;
    });
    return () => {
      gone = true;
    };
  });

  // The thumbnail of the reference photo is cut square.
  const small = (photo: SpeciesImage) => (photo.thumb.startsWith('/data/plant-images/') ? photo.url : photo.thumb);

  let width = $state(0);
  let broken = $state.raw<ReadonlySet<string>>(new Set());
  const photos = $derived(species && scores ? byScore(species.images, scores).filter((p) => !broken.has(p.id)) : []);
  const columns = $derived(width ? intoColumns(photos, width < 640 ? 2 : width < 1000 ? 3 : 4) : []);

  let mine = $state<Record<string, Vote>>({});
  let failed = $state(false);
  const myVote = (id: string): Vote => mine[id] ?? votes.mine(id);
  async function vote(id: string, pressed: Vote): Promise<void> {
    const before = myVote(id);
    mine[id] = before === pressed ? 0 : pressed;
    failed = false;
    try {
      await votes.vote(id, mine[id]);
    } catch {
      mine[id] = before;
      failed = true;
    }
  }

  let dialog: HTMLDialogElement | undefined = $state();
  let large = $state.raw<SpeciesImage>();
  function enlarge(photo: SpeciesImage): void {
    large = photo;
    dialog?.showModal();
  }
  const alt = $derived(t('photo.alt', { name: species?.primaryName ?? '' }));
</script>

<svelte:head><title>{species ? t('gallery.title', { name: species.primaryName }) : t('gallery.open')} · {t('app.name')}</title></svelte:head>

<IconButton class="back" look="quiet" icon="back" {...backTo(`/species/${page.params.id}`, species?.primaryName ?? t('species.back'))} />

{#snippet thumbs(photo: SpeciesImage)}
  {#if photos.length > 1}
    <span class="thumbs">
      <button type="button" aria-label={t('gallery.like')} title={t('gallery.like')} aria-pressed={myVote(photo.id) === 1} onclick={() => vote(photo.id, 1)}><ActionIcon name="like" size={17} /></button>
      <button type="button" aria-label={t('gallery.dislike')} title={t('gallery.dislike')} aria-pressed={myVote(photo.id) === -1} onclick={() => vote(photo.id, -1)}><ActionIcon name="dislike" size={17} /></button>
    </span>
  {/if}
{/snippet}

{#if plantDb.error && !plantDb.db}
  <p class="card" role="alert">{t('search.error')}</p>
{:else if !plantDb.db}
  <p class="muted">{t('search.loading')}</p>
{:else if !species}
  <p class="card">{t('species.not_found')}</p>
{:else}
  <h1>{species.primaryName}</h1>
  <div class="gallery" bind:clientWidth={width}>
    {#each columns as column, i (i)}
      <div>
        {#each column as photo (photo.id)}
          <figure>
            <button type="button" class="open" aria-label={t('photo.enlarge')} onclick={() => enlarge(photo)}>
              <img src={small(photo)} {alt} width={photo.width} height={photo.height} loading="lazy" decoding="async"
                onerror={() => (broken = new Set([...broken, photo.id]))} />
            </button>
            <figcaption><span class="credit"><PhotoCredit image={photo} short /></span>{@render thumbs(photo)}</figcaption>
          </figure>
        {/each}
      </div>
    {/each}
  </div>
  <p role="status">{#if failed}{t('plants.action_failed')}{/if}</p>

  <dialog bind:this={dialog} aria-label={alt} onclose={() => (large = undefined)} onclick={(e) => { if (e.target === dialog) dialog?.close(); }}>
    {#if large}
      <button type="button" class="close" onclick={() => dialog?.close()} aria-label={t('photo.close')}><ActionIcon name="close" size={24} /></button>
      <img src={large.url} {alt} width={large.width} height={large.height} />
      <p><span class="credit"><PhotoCredit image={large} /></span>{@render thumbs(large)}</p>
    {/if}
  </dialog>
{/if}

<style>
  .gallery { display: flex; align-items: start; gap: 12px; margin-top: 20px; }
  .gallery > div { flex: 1; display: grid; gap: 12px; min-width: 0; }
  figure { margin: 0; }
  .open { display: block; width: 100%; padding: 0; border: 0; border-radius: var(--rjp-radius-sm); overflow: hidden; background: var(--stage); cursor: zoom-in; }
  .open img { display: block; width: 100%; height: auto; }
  figcaption { display: flex; align-items: center; justify-content: space-between; gap: 4px; min-height: 40px; }
  .credit { min-width: 0; font-size: 0.75rem; line-height: 1.25; color: var(--muted); overflow-wrap: anywhere; }
  .thumbs { flex: none; display: flex; margin-right: -8px; }
  .thumbs button { display: grid; place-items: center; width: 34px; height: 40px; padding: 0; border: 0; background: none; color: var(--muted); cursor: pointer; }
  .thumbs button:hover { color: var(--text); }
  .thumbs button[aria-pressed='true'] { color: var(--text); }
  .thumbs button[aria-pressed='true'] :global(svg) { fill: color-mix(in srgb, currentColor 30%, transparent); }
  @media (min-width: 640px) { .gallery, .gallery > div { gap: 18px; } }

  dialog {
    width: 100vw; height: 100dvh; max-width: none; max-height: none; margin: 0; padding: var(--rjp-spacing-md);
    border: 0; background: rgb(0 0 0 / 0.92); color: #eee;
  }
  dialog[open] { display: flex; flex-direction: column; align-items: center; justify-content: center; gap: var(--rjp-spacing-sm); }
  dialog img { max-width: 100%; max-height: calc(100dvh - 130px); width: auto; height: auto; object-fit: contain; }
  dialog p { display: flex; align-items: center; gap: 16px; margin: 0; }
  dialog .credit, dialog .thumbs button { color: #ccc; }
  dialog .thumbs button:hover, dialog .thumbs button[aria-pressed='true'] { color: #fff; }
  .close {
    position: absolute; top: var(--rjp-spacing-sm); right: var(--rjp-spacing-sm); width: var(--tap); height: var(--tap);
    display: grid; place-items: center; border: 0; border-radius: 50%; background: rgb(255 255 255 / 0.18); color: #fff; cursor: pointer;
  }
</style>

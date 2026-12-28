<script lang="ts">
  // The pot, the size, the photo and the drawing of a plant of your own. Every choice is saved at once and shows on the plant above.
  import { page } from '$app/state';
  import { Scissors } from '@lucide/svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { plantDb } from '#lib/plantdb/index.svelte.ts';
  import { browseSpecies, getSpecies, searchSpecies } from '#lib/plantdb/query.ts';
  import Plant from '#lib/draw/Plant.svelte';
  import { decorationColour, drawPlant } from '#lib/draw/plant.ts';
  import { lookOptions, POT_COLOURS, POT_DECORATIONS, POT_SHAPES } from '#lib/draw/species.ts';
  import { frontRowFirst } from '#lib/search/frontRow.ts';
  import { Cutter } from '#lib/cutout/cutter.ts';
  import CutoutPhoto from '#lib/photo/CutoutPhoto.svelte';
  import CutoutPlant from '#lib/photo/CutoutPlant.svelte';
  import Framed from '#lib/photo/Framed.svelte';
  import { shrink } from '#lib/photo/shrink.ts';
  import MyPlant from '#lib/plants/MyPlant.svelte';
  import { intervalsAfter } from '#lib/plants/species-change.ts';
  import UserDbNotice from '#lib/plants/UserDbNotice.svelte';
  import ActionIcon from '#lib/ui/ActionIcon.svelte';
  import IconButton from '#lib/ui/IconButton.svelte';
  import { userDb } from '#lib/userdb/index.svelte.ts';
  import type { Picture, PlantLook, PlantRow, ReminderRow } from '#lib/userdb/repo.ts';

  const TABS = ['pot', 'size', 'photo', 'drawing', 'name'] as const;
  const WIDTHS = [9, 12, 15, 17, 21, 25, 30];
  const LIGHTS = ['full_sun', 'bright_indirect', 'partial_shade', 'shade'] as const;
  const HEIGHT = { min: 5, max: 250, step: 5, start: 40 };
  const SHOWN = 30;

  const id = page.params.id!;
  const t = $derived(i18n.t);

  let plant = $state.raw<PlantRow | null | undefined>(undefined);
  let look = $state.raw<PlantLook | null>(null);
  /** The plant when this screen opened, to go back to its species. */
  let was = $state.raw<{ plant: PlantRow; reminders: ReminderRow[] } | undefined>(undefined);
  let failed = $state(false);
  let loadFailed = $state(false);
  let tab = $state<(typeof TABS)[number]>(TABS.find((key) => key === page.url.searchParams.get('tab')) ?? 'pot');
  let query = $state('');
  let speciesQuery = $state('');
  let photoId = $state<string | null>(null);
  /** The photo that was just deleted, until another one comes in its place. */
  let removed = $state.raw<Picture | undefined>(undefined);
  let photoBusy = $state(false);
  let photoError = $state(false);
  /** Its photo, with which part of it is the plant. */
  let picture = $state.raw<Picture | undefined>(undefined);
  let cutting = $state(false);
  let cutProblem = $state<'look.cutout_none' | 'look.cutout_error' | undefined>(undefined);
  /** The cut-outs before the last taps. */
  let before = $state.raw<Uint8Array[]>([]);
  const cutter = new Cutter();
  /** What is chosen, also while the app is still cutting. */
  const shownAs = $derived(cutting ? 'cutout' : look?.shownAs);
  $effect(() => () => cutter.close());

  $effect(() => {
    if (userDb.status !== 'ready' || plant !== undefined) return;
    Promise.all([userDb.call('getPlant', id), userDb.call('listReminders', id)]).then(
      ([row, reminders]) => {
        plant = row ?? null;
        was = row && { plant: row, reminders };
        look = row?.look ?? null;
        photoId = row?.photoId ?? null;
        nickname = row?.nickname ?? '';
        location = row?.location ?? '';
      },
      () => (loadFailed = true)
    );
  });
  $effect(() => {
    if (tab !== 'photo' || !photoId || picture) return;
    const wanted = photoId;
    userDb.call('getPhoto', wanted).then((found) => { if (photoId === wanted) picture ??= found; }, () => {});
  });
  $effect(() => {
    if (plant) void plantDb.load().catch(() => {});
  });

  const speciesOf = (speciesId: string | null | undefined) => (speciesId && plantDb.db ? getSpecies(plantDb.db, speciesId, i18n.language) : undefined);
  const species = $derived(speciesOf(plant?.speciesId));
  const name = $derived(plant?.nickname ?? species?.primaryName ?? t('plants.unknown_species'));
  const drawn = $derived(lookOptions(id, look));
  const colour = $derived(Object.entries(POT_COLOURS).find(([, hex]) => hex === drawn.pot)?.[0]);
  const speciesName = $derived(species?.primaryName ?? t('plants.unknown_species'));
  const found = $derived.by(() => {
    if (!plantDb.db) return [];
    // Another species is a rare correction, so its list waits for a name.
    if (tab === 'name') return speciesQuery.trim() ? searchSpecies(plantDb.db, speciesQuery, i18n.language).slice(0, SHOWN) : [];
    if (tab !== 'drawing') return [];
    return (query.trim() ? searchSpecies(plantDb.db, query, i18n.language) : frontRowFirst(browseSpecies(plantDb.db, [], i18n.language))).slice(0, SHOWN);
  });

  /** Shows a change at once; `save` is false while a slider is still moving. */
  function change(patch: Partial<PlantLook>, save = true): void {
    if (!look) return;
    look = { ...look, ...patch };
    if (!save) return;
    userDb.call('setLook', id, look).then(() => (failed = false), () => (failed = true));
  }

  /** Another species for this plant, or the one it had when this screen opened. Everything that was logged stays. */
  function setSpecies(speciesId: string | null): void {
    if (!plant || !look || !was || speciesId === plant.speciesId) return;
    const back = speciesId === was.plant.speciesId;
    const drawing = back ? was.plant.look.drawing : null;
    const before = { ...was, care: speciesOf(was.plant.speciesId)?.care };
    const intervals = back
      ? Object.fromEntries(was.reminders.map((r) => [r.kind, r.intervalDays]))
      : intervalsAfter(before, speciesOf(speciesId)?.care, look);
    plant = { ...plant, speciesId };
    look = { ...look, drawing };
    userDb.call('setSpecies', id, { speciesId, drawing, intervals, ...(back ? { rhythmSince: was.plant.rhythmSince } : {}) })
      .then(() => (failed = false), () => (failed = true));
  }

  // Typed, so saved with a button.
  let nickname = $state('');
  let location = $state('');
  let namesSaved = $state(false);
  async function saveNames(event: SubmitEvent): Promise<void> {
    event.preventDefault();
    try {
      await userDb.call('updatePlant', id, { nickname, location });
      namesSaved = true;
      failed = false;
    } catch {
      failed = true;
    }
  }

  async function pick(event: Event & { currentTarget: HTMLInputElement }): Promise<void> {
    const file = event.currentTarget.files?.[0];
    event.currentTarget.value = '';
    if (!file || photoBusy) return;
    photoBusy = true;
    photoError = false;
    try {
      const picture = await shrink(file).catch(() => undefined);
      if (picture) await setPhoto(picture);
      else photoError = true;
    } finally {
      photoBusy = false;
    }
  }

  async function setPhoto(next: Picture): Promise<void> {
    try {
      photoId = await userDb.call('setPhoto', id, next);
      picture = next;
      before = [];
      cutProblem = undefined;
      if (look) look = { ...look, shownAs: next.cutout ? 'cutout' : 'framed' };
      removed = undefined;
      failed = false;
    } catch {
      failed = true;
    }
  }

  async function removePhoto(): Promise<void> {
    if (!photoId) return;
    try {
      const old = await userDb.call('getPhoto', photoId);
      await userDb.call('removePhoto', id);
      removed = old;
      picture = undefined;
      before = [];
      cutProblem = undefined;
      photoId = null;
      if (look) look = { ...look, shownAs: null };
      failed = false;
    } catch {
      failed = true;
    }
  }

  /** Shows the plant without its background. The first time, the site downloads the model for it. */
  function showCutout(): Promise<void> | void {
    if (picture?.cutout) return change({ shownAs: 'cutout' });
    return cut(async (photo) => {
      const cutout = await cutter.cut(photo.jpeg);
      if (!cutout) cutProblem = 'look.cutout_none';
      return cutout;
    });
  }

  const tapPhoto = (x: number, y: number): Promise<void> =>
    cut(async (photo) => {
      const old = photo.cutout!;
      const next = await cutter.tap(photo.jpeg, old, x, y);
      // Taking everything away would leave nothing to show.
      if (!next?.some((byte) => byte) || next.every((byte, i) => byte === old[i])) return undefined;
      before = [...before, old];
      return next;
    });

  async function undoTap(): Promise<void> {
    const last = before.at(-1);
    await cut(async () => last);
    before = before.slice(0, -1);
  }

  async function cut(make: (photo: Picture) => Promise<Uint8Array | undefined>): Promise<void> {
    const [photo, wanted] = [picture, photoId];
    if (!photo || !wanted || cutting) return;
    cutting = true;
    cutProblem = undefined;
    try {
      const cutout = await make(photo);
      // Another photo may have come in its place.
      if (!cutout || photoId !== wanted) return;
      await userDb.call('setCutout', id, wanted, cutout);
      picture = { ...photo, cutout };
      if (look) look = { ...look, shownAs: 'cutout' };
    } catch {
      cutProblem = 'look.cutout_error';
    } finally {
      cutting = false;
    }
  }

  /** A pot without a plant: the same drawing, with nothing in it. */
  const potOnly = (options: Parameters<typeof drawPlant>[1]) => drawPlant({ layers: [] }, { pot: drawn.pot!, potShape: drawn.potShape!, ...options });

  function onTabKey(event: KeyboardEvent): void {
    const step = { ArrowRight: 1, ArrowLeft: -1 }[event.key];
    if (!step) return;
    event.preventDefault();
    tab = TABS[(TABS.indexOf(tab) + step + TABS.length) % TABS.length]!;
    document.getElementById(`tab-${tab}`)?.focus();
  }
</script>

<svelte:head><title>{t('look.title')} · {t('app.name')}</title></svelte:head>

{#snippet results(typed: string, chosen: string | undefined, choose: (hit: (typeof found)[number]) => void)}
  {#if plantDb.error && !plantDb.db}
    <p role="alert">{t('search.error')}</p>
  {:else if plantDb.db && typed.trim() && found.length === 0}
    <p class="muted" role="status">{t('search.none', { query: typed })}</p>
  {:else}
    <ul class="drawings">
      {#each found as hit, i (hit.id)}
        <li><button type="button" aria-pressed={chosen === hit.scientificName} onclick={() => choose(hit)}>
          <Plant species={hit.scientificName} lazy={i > 8} /><span>{hit.primaryName}</span></button></li>
      {/each}
    </ul>
  {/if}
{/snippet}

{#if !plant || !look}
  <IconButton class="back" look="quiet" href="/plants/{id}" icon="back" label={t('look.back')} />
{/if}

{#if userDb.status !== 'ready'}
  <UserDbNotice />
{:else if loadFailed}
  <p class="card" role="alert">{t('userdb.error')}</p>
{:else if plant === undefined}
  <p class="muted" aria-live="polite">{t('userdb.loading')}</p>
{:else if plant === null || !look}
  <p class="card">{t('plants.not_found')}</p>
{:else}
  <div class="page">
    <div class="plantstage bleed">
      <IconButton class="back" look="quiet" href="/plants/{id}" icon="back" label={t('look.back')} />
      <h1 class="sr-only">{t('look.title')}</h1>
      <!-- The other tabs are about the drawing, so they show it, also when a photo stands on the shelf. -->
      <div class="drawing"><MyPlant {id} species={species?.scientificName ?? ''} look={tab === 'photo' ? look : { ...look, shownAs: null }} {photoId} {picture} /></div>
    </div>

    <div class="controls">
      <div class="tabs" role="tablist" aria-label={t('look.title')}>
        {#each TABS as key (key)}
          <button type="button" role="tab" id="tab-{key}" aria-selected={tab === key} aria-controls="panel" tabindex={tab === key ? 0 : -1}
            onclick={() => (tab = key)} onkeydown={onTabKey} aria-label={t(`look.tab.${key}`)} title={t(`look.tab.${key}`)}><ActionIcon name={key} /></button>
        {/each}
      </div>
      {#if failed}<p class="card" role="alert">{t('plants.action_failed')}</p>{/if}

      <div id="panel" role="tabpanel" aria-labelledby="tab-{tab}">
        {#if tab === 'pot'}
          <fieldset>
            <legend>{t('look.colour')}</legend>
            <div class="options">
              {#each Object.entries(POT_COLOURS) as [key, hex] (key)}
                <label class="swatch"><input type="radio" name="colour" checked={colour === key} onchange={() => change({ potColour: key })} />
                  <span style:background={hex}></span><b class="sr-only">{t(`look.colour.${key}`)}</b></label>
              {/each}
            </div>
          </fieldset>
          <fieldset>
            <legend>{t('look.shape')}</legend>
            <div class="options">
              {#each POT_SHAPES as key, i (key)}
                <label class="pot"><input type="radio" name="shape" checked={drawn.potShape === i} onchange={() => change({ potShape: key })} />
                  <span><svg viewBox="80 298 140 104" aria-hidden="true">{@html potOnly({ potShape: i as 0 | 1 | 2 | 3 })}</svg></span><b class="sr-only">{t(`look.shape.${key}`)}</b></label>
              {/each}
            </div>
          </fieldset>
          <fieldset>
            <legend>{t('look.decoration')}</legend>
            <div class="options">
              {#each [undefined, ...POT_DECORATIONS] as key (key)}
                <label class="pot"><input type="radio" name="decoration" checked={drawn.decoration === key} onchange={() => change({ potDecoration: key ?? null })} />
                  <span><svg viewBox="80 298 140 104" aria-hidden="true">{@html potOnly({ decoration: key, decorationColour: drawn.decorationColour })}</svg></span><b class="sr-only">{t(`look.decoration.${key ?? 'none'}`)}</b></label>
              {/each}
            </div>
          </fieldset>
          {#if drawn.decoration}
            <fieldset>
              <legend>{t('look.decoration_colour')}</legend>
              <div class="options">
                {#each Object.entries(POT_COLOURS).filter(([, hex]) => hex !== drawn.pot) as [key, hex] (key)}
                  <label class="swatch"><input type="radio" name="decoration-colour" checked={decorationColour(drawn.pot!, drawn.decorationColour) === hex} onchange={() => change({ potDecorationColour: key })} />
                    <span style:background={hex}></span><b class="sr-only">{t(`look.colour.${key}`)}</b></label>
                {/each}
              </div>
            </fieldset>
          {/if}
        {:else if tab === 'size'}
          <div class="field">
            <label for="height">{t('look.height')}</label>
            <output for="height">{look.heightCm === null ? t('look.not_set') : t('look.cm', { cm: look.heightCm })}</output>
            <input id="height" type="range" min={HEIGHT.min} max={HEIGHT.max} step={HEIGHT.step} value={look.heightCm ?? HEIGHT.start}
              aria-valuetext={look.heightCm === null ? t('look.not_set') : t('look.cm', { cm: look.heightCm })}
              oninput={(e) => change({ heightCm: e.currentTarget.valueAsNumber }, false)}
              onchange={(e) => change({ heightCm: e.currentTarget.valueAsNumber })} />
            <p class="muted">{t('look.height_hint')}</p>
            {#if look.heightCm !== null}<IconButton class="clear" icon="reset" label={t('look.clear_height')} onclick={() => change({ heightCm: null })} />{/if}
          </div>
          <fieldset>
            <legend>{t('look.width')}</legend>
            <div class="options">
              {#each [null, ...WIDTHS] as cm (cm)}
                <label class="chip"><input type="radio" name="width" checked={look.potDiameterCm === cm} onchange={() => change({ potDiameterCm: cm })} />
                  <span>{cm === null ? t('look.width_unknown') : t('look.cm', { cm })}</span></label>
              {/each}
            </div>
          </fieldset>
          <fieldset>
            <legend>{t('look.light')}</legend>
            <div class="options">
              {#each [null, ...LIGHTS] as light (light)}
                <label class="chip"><input type="radio" name="light" checked={look.light === light} onchange={() => change({ light })} />
                  <span>{t(`look.light.${light ?? 'unknown'}`)}</span></label>
              {/each}
            </div>
          </fieldset>
        {:else if tab === 'photo'}
          {#if photoId}
            <fieldset>
              <legend>{t('look.shown')}</legend>
              <div class="options">
                <label class="shown"><input type="radio" name="shown" checked={shownAs === 'cutout'} disabled={!picture} onchange={showCutout} />
                  <span>{#if picture?.cutout}<CutoutPlant id={photoId} {picture} />{:else}<Scissors size={36} aria-hidden="true" />{/if}</span>
                  <b>{t('look.shown.cutout')}</b></label>
                {#each ['framed', null] as shown (shown)}
                  <label class="shown"><input type="radio" name="shown" checked={shown ? shownAs === shown : shownAs !== 'framed' && shownAs !== 'cutout'} onchange={() => change({ shownAs: shown })} />
                    <span>{#if shown}<Framed id={photoId} />{:else}<Plant species={species?.scientificName ?? ''} seed={id} {look} />{/if}</span>
                    <b>{t(`look.shown.${shown ?? 'drawing'}`)}</b></label>
                {/each}
              </div>
            </fieldset>
            <p class={["status", { muted: !cutting && !cutProblem }]} role="status">{cutting ? t('look.cutting') : cutProblem ? t(cutProblem) : picture && !picture.cutout ? t('look.cutout_size') : ''}</p>
            {#if look.shownAs === 'cutout' && picture?.cutout}
              <h2>{t('look.cutout_fix')}</h2>
              <p class="muted hint">{t('look.cutout_hint')}</p>
              <CutoutPhoto {picture} label={t('look.cutout_photo')} busy={cutting} ontap={tapPhoto} />
              {#if before.length}<IconButton class="clear" icon="undo" label={t('look.cutout_undo')} disabled={cutting} onclick={undoTap} />{/if}
            {/if}
          {/if}
          <h2>{t(photoId ? 'look.photo_other' : 'look.photo')}</h2>
          <div class="photo" aria-busy={photoBusy}>
            <!-- Only a phone or tablet opens its camera for this. -->
            <label class="icon-button camera" title={t('look.photo_take')}><input aria-label={t('look.photo_take')} type="file" accept="image/*" capture="environment" disabled={photoBusy} onchange={pick} /><ActionIcon name="camera" /></label>
            <label class="icon-button" title={t('look.photo_choose')}><input aria-label={t('look.photo_choose')} type="file" accept="image/*" disabled={photoBusy} onchange={pick} /><ActionIcon name="photo" /></label>
            {#if photoId}<IconButton class="clear" icon="remove" label={t('look.photo_remove')} onclick={removePhoto} />
            {:else if removed}<IconButton class="clear" icon="undo" label={t('look.photo_undo')} onclick={() => removed && setPhoto(removed)} />{/if}
          </div>
          {#if photoError}<p role="alert">{t('look.photo_error')}</p>{/if}
        {:else if tab === 'name'}
          <form class="names" onsubmit={saveNames} oninput={() => (namesSaved = false)}>
            <label>{t('plants.nickname')}<input class="text" bind:value={nickname} autocomplete="off" maxlength="80" /></label>
            <label>{t('plants.location')}<input class="text" bind:value={location} autocomplete="off" maxlength="80" /></label>
            <div>
              <button class="icon-button main" type="submit" aria-label={t('plants.save')} title={t('plants.save')}><ActionIcon name="check" /></button>
              <span role="status">{namesSaved ? t('plants.saved') : ''}</span>
            </div>
          </form>
          <div class="field species">
            <label for="species">{t('look.species')}</label>
            <p role="status">{t('look.species_now', { name: speciesName })}</p>
            <p class="muted">{t('look.species_keep')}</p>
            <!-- In one row, so that the plants below stay where they are when the button comes. -->
            <div class="find">
              <input id="species" class="text" type="search" bind:value={speciesQuery} placeholder={t('look.drawing_search')} autocomplete="off" spellcheck="false" />
              {#if was && plant.speciesId !== was.plant.speciesId}
                <IconButton icon="undo" label={t('look.species_undo', { name: speciesOf(was.plant.speciesId)?.primaryName ?? t('plants.unknown_species') })} onclick={() => setSpecies(was!.plant.speciesId)} />
              {/if}
            </div>
          </div>
          {@render results(speciesQuery, species?.scientificName, (hit) => setSpecies(hit.id))}
        {:else}
          <div class="field">
            <label for="drawing">{t('look.drawing')}</label>
            <input id="drawing" class="text" type="search" bind:value={query} placeholder={t('look.drawing_search')} autocomplete="off" spellcheck="false" />
            {#if look.drawing}<IconButton class="clear" icon="reset" label={t('look.drawing_reset')} onclick={() => change({ drawing: null })} />{/if}
          </div>
          {@render results(query, look.drawing ?? species?.scientificName, (hit) => change({ drawing: hit.scientificName }))}
        {/if}
      </div>
    </div>
  </div>
{/if}

<style>
  /* The plant stays in view while the choices below it scroll. */
  .plantstage { position: sticky; top: 0; z-index: 2; --floor-h: 56px; }
  .drawing { width: min(52%, 27svh); margin: 0 auto 10px; }
  .controls { max-width: 640px; margin: 0 auto; padding-top: 20px; }

  .tabs { display: flex; gap: 4px; padding: 4px; border-radius: var(--rjp-radius-md); background: var(--surface); }
  .tabs button { display: grid; place-items: center; flex: 1; min-height: 48px; padding: 0; border: 0; border-radius: var(--rjp-radius-sm); background: none; color: var(--text); font: inherit; font-weight: 700; cursor: pointer; }
  .tabs button[aria-selected='true'] { background: var(--text); color: var(--bg); }

  fieldset { min-width: 0; margin: 28px 0 0; padding: 0; border: 0; }
  legend, .field label { padding: 0; font-size: 1.15rem; font-weight: 700; letter-spacing: -0.02em; }
  .options { display: flex; flex-wrap: wrap; gap: 10px; margin-top: 12px; }
  .options label { position: relative; cursor: pointer; }
  /* Not below the plant or the menu when the keyboard moves to it. */
  .options input { scroll-margin: 50svh 0 110px; }
  .options input { position: absolute; inset: 0; width: 100%; height: 100%; margin: 0; opacity: 0; cursor: pointer; }
  .options span { display: flex; align-items: center; justify-content: center; }
  .options :focus-visible + span { outline: 3px solid var(--text); outline-offset: 4px; }
  .swatch span { width: 48px; height: 48px; border: 2px solid var(--control); border-radius: 50%; }
  .swatch :checked + span { border: 4px solid var(--bg); box-shadow: 0 0 0 3px var(--text); }
  .pot span { width: 78px; height: 70px; border: 2px solid transparent; border-radius: var(--rjp-radius-md); background: var(--floor); }
  .pot svg { display: block; width: 60px; }
  .pot :checked + span { border: 3px solid var(--text); }
  .chip span { min-height: var(--tap); padding: 0 16px; border: 2px solid var(--text); border-radius: var(--rjp-radius-md); font-weight: 600; }
  .chip :checked + span { background: var(--text); color: var(--bg); }

  .shown { display: grid; flex: 0 1 116px; min-width: 0; justify-items: center; align-content: start; gap: 6px; text-align: center; }
  .options:has(> .shown) { flex-wrap: nowrap; }
  .options .shown span { width: 100%; aspect-ratio: 4 / 5; padding: 8px; box-sizing: border-box; border: 3px solid transparent; border-radius: var(--rjp-radius-md); background: var(--floor); }
  .options .shown :checked + span { border-color: var(--text); }
  /* Its own line, so that nothing jumps with every tap. */
  .status { min-height: 1.5em; margin: 10px 0 0; }
  .hint { margin: -8px 0 12px; }
  .photo { display: flex; flex-wrap: wrap; gap: 10px; margin-bottom: 12px; }
  .photo label { position: relative; cursor: pointer; }
  .photo input { position: absolute; inset: 0; width: 100%; height: 100%; opacity: 0; cursor: pointer; }
  .photo input::file-selector-button { cursor: pointer; }
  .photo label:focus-within { outline: 3px solid var(--text); outline-offset: 4px; }
  .photo[aria-busy='true'] { opacity: 0.6; }
  @media (hover: hover) and (pointer: fine) { .camera { display: none; } }
  h2 { margin: 28px 0 12px; font-size: 1.15rem; font-weight: 700; letter-spacing: -0.02em; }

  .field { display: grid; grid-template-columns: 1fr auto; align-items: baseline; gap: 4px 12px; margin-top: 28px; }
  .field > :not(label, output) { grid-column: 1 / -1; }
  .field output { font-weight: 700; }
  .field p { margin: 0; }
  [type='range'] { width: 100%; height: var(--tap); margin: 0; accent-color: var(--primary); cursor: pointer; }
  .text { width: 100%; min-height: 48px; margin-top: 8px; padding: 0 14px; border: 2px solid var(--control); border-radius: var(--rjp-radius-sm); background: var(--surface); color: var(--text); font: inherit; }
  .field > :global(.clear) { justify-self: start; margin-top: 8px; }
  .species { margin-top: 44px; }
  .find { display: flex; align-items: center; gap: 10px; margin-top: 8px; }
  .find .text { flex: 1; min-width: 0; margin: 0; }
  .names { display: grid; gap: 20px; margin-top: 28px; }
  .names label { font-size: 1.15rem; font-weight: 700; letter-spacing: -0.02em; }
  .names > div { display: flex; align-items: center; gap: 14px; }

  .drawings { display: grid; grid-template-columns: repeat(auto-fill, minmax(100px, 1fr)); gap: 10px; margin: 12px 0 0; padding: 0; list-style: none; }
  .drawings button { display: block; width: 100%; height: 100%; padding: 12px 8px 10px; border: 3px solid transparent; border-radius: var(--rjp-radius-md); background: none; color: var(--text); font: inherit; font-size: 0.92rem; font-weight: 600; line-height: 1.2; hyphens: auto; overflow-wrap: anywhere; cursor: pointer; }
  .drawings button:hover { background: var(--floor); }
  .drawings button[aria-pressed='true'] { border-color: var(--text); }
  .drawings span { display: block; margin-top: 8px; }

  @media (min-width: 860px) {
    .page { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1.15fr); gap: 48px; align-items: start; }
    .plantstage { top: 24px; margin: 0; padding: 12px 24px 0; border-radius: var(--rjp-radius-lg); --floor-h: 90px; }
    .drawing { width: min(80%, 48svh); }
    .controls { width: 100%; padding-top: 0; }
  }
</style>

<script lang="ts">
  // The species' reference photo: tap to see it enlarged, full screen. The attribution is always visible
  // under the photo and in the enlarged view (CC BY requires it).
  import { Maximize2, X } from '@lucide/svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import type { SpeciesImage } from '#lib/plantdb/query.ts';
  import { photoAuthor } from '#lib/plants/format.ts';

  let { image, name, compact = false }: { image: SpeciesImage; name: string; compact?: boolean } = $props();
  let dialog: HTMLDialogElement | undefined = $state();
  let failed = $state(false);
  $effect(() => {
    void image.url;
    failed = false;
  });

  const LICENCE_URLS: Record<string, string> = {
    'CC0-1.0': 'https://creativecommons.org/publicdomain/zero/1.0/',
    'CC-BY-4.0': 'https://creativecommons.org/licenses/by/4.0/',
    'CC-BY-SA-4.0': 'https://creativecommons.org/licenses/by-sa/4.0/',
    'CC-BY-NC-SA-4.0': 'https://creativecommons.org/licenses/by-nc-sa/4.0/'
  };
  const alt = $derived(i18n.t('photo.alt', { name }));
  const author = $derived(photoAuthor(image.attribution));
  // CC-BY-SA-4.0 -> CC BY-SA 4.0 (the way Creative Commons writes it)
  const licenceLabel = (spdx: string) => spdx.replace(/^CC-/, 'CC ').replace(/-(\d)/, ' $1');
</script>

{#snippet credit()}
  <a href={image.sourceUrl} target="_blank" rel="noopener noreferrer">{author ? i18n.t('photo.credit', { author }) : i18n.t('photo.credit_anonymous')}</a>
  · {#if LICENCE_URLS[image.licence]}<a href={LICENCE_URLS[image.licence]} target="_blank" rel="noopener noreferrer"
      >{licenceLabel(image.licence)}</a>{:else}{licenceLabel(image.licence)}{/if}
{/snippet}

{#if !failed}
  <figure class:compact>
    <button type="button" class="open" onclick={() => dialog?.showModal()} aria-label={i18n.t('photo.enlarge')}>
      <img src={image.url} {alt} width={image.width} height={image.height} decoding="async"
        onerror={() => (failed = true)} />
      <span class="hint" aria-hidden="true"><Maximize2 size={18} /></span>
    </button>
    <figcaption>{@render credit()}</figcaption>
  </figure>

  <dialog bind:this={dialog} aria-label={alt} onclick={(e) => { if (e.target === dialog) dialog?.close(); }}>
    <button type="button" class="close" onclick={() => dialog?.close()} aria-label={i18n.t('photo.close')}>
      <X size={24} aria-hidden="true" />
    </button>
    <img src={image.url} {alt} width={image.width} height={image.height} />
    <p class="credit">{@render credit()}</p>
  </dialog>
{/if}

<style>
  figure { margin: var(--rjp-spacing-md) 0; }
  .open {
    position: relative; display: block; width: 100%; padding: 0; border: 0; cursor: zoom-in;
    border-radius: var(--rjp-radius-lg); overflow: hidden; background: var(--surface);
  }
  .open img { display: block; width: 100%; height: auto; max-height: 60vh; object-fit: cover; }
  .compact .open img { max-height: 240px; }
  .hint {
    position: absolute; right: var(--rjp-spacing-sm); bottom: var(--rjp-spacing-sm); display: grid; place-items: center;
    width: 36px; height: 36px; border-radius: 999px; background: rgb(0 0 0 / 0.55); color: #fff;
  }
  figcaption, .credit { font-size: 0.8rem; color: var(--muted); margin-top: var(--rjp-spacing-xs); overflow-wrap: anywhere; }
  figcaption a, .credit a { color: inherit; }
  dialog {
    width: 100vw; height: 100dvh; max-width: none; max-height: none; margin: 0; padding: var(--rjp-spacing-md);
    border: 0; background: rgb(0 0 0 / 0.92); color: #eee;
  }
  dialog[open] { display: flex; flex-direction: column; align-items: center; justify-content: center; gap: var(--rjp-spacing-sm); }
  dialog::backdrop { background: rgb(0 0 0 / 0.6); }
  dialog img { max-width: 100%; max-height: calc(100dvh - 120px); width: auto; height: auto; object-fit: contain; }
  dialog .credit { color: #ccc; text-align: center; }
  .close {
    position: absolute; top: var(--rjp-spacing-sm); right: var(--rjp-spacing-sm); width: var(--tap); height: var(--tap);
    display: grid; place-items: center; border: 0; border-radius: 999px; background: rgb(255 255 255 / 0.15); color: #fff; cursor: pointer;
  }
</style>

<script lang="ts">
  // Scans a QR code with the camera, live. Where the camera may not be used, a phone can still take a photo of the code.
  import { onDestroy, onMount, tick } from 'svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { canScan, readQr, watch } from './scan.ts';

  interface Props {
    /** False when this is not a code that can be used here. */
    onfound: (text: string) => boolean;
  }
  let { onfound }: Props = $props();
  const t = $derived(i18n.t);

  let offered = $state(false);
  let dialog = $state<HTMLDialogElement>();
  let video = $state<HTMLVideoElement>();
  let input = $state<HTMLInputElement>();
  let live = $state(false);
  let busy = $state(false);
  let problem = $state<'sync.scan_denied' | 'sync.scan_other' | 'sync.scan_none'>();
  let camera: AbortController | undefined;

  onMount(() => void canScan().then((yes) => (offered = yes)));
  onDestroy(stop);

  function stop(): void {
    camera?.abort();
    camera = undefined;
  }

  function found(text: string): void {
    if (!onfound(text)) problem = 'sync.scan_other';
    else dialog?.close();
  }

  async function open(): Promise<void> {
    problem = undefined;
    live = true;
    const mine = (camera = new AbortController());
    await tick();
    dialog?.showModal();
    try {
      await watch(video!, found, mine.signal);
    } catch {
      if (mine.signal.aborted) return;
      stop();
      live = false;
      problem = 'sync.scan_denied';
    }
  }

  async function look(event: Event & { currentTarget: HTMLInputElement }): Promise<void> {
    const file = event.currentTarget.files?.[0];
    event.currentTarget.value = '';
    if (!file) return;
    busy = true;
    problem = undefined;
    const text = await readQr(file).catch(() => undefined);
    busy = false;
    if (text === undefined || !onfound(text)) problem = 'sync.scan_none';
    else dialog?.close();
  }
</script>

<!-- The phone stops the camera of a page in the background. -->
<svelte:document onvisibilitychange={() => { if (document.hidden && live) dialog?.close(); }} />

{#if offered}
  <div><button class="button secondary" type="button" aria-haspopup="dialog" onclick={open}>{t('sync.scan')}</button></div>
{/if}

<dialog bind:this={dialog} aria-labelledby="scan" onclose={stop} onclick={(e) => { if (e.target === dialog) dialog?.close(); }}>
  <div class="inside">
    <h2 id="scan">{t('sync.scan')}</h2>
    {#if live}
      <p>{t('sync.scan_aim')}</p>
      <!-- svelte-ignore a11y_media_has_caption -->
      <video bind:this={video} playsinline muted></video>
    {/if}
    <p role="alert">{problem ? t(problem) : ''}</p>
    <div class="actions">
      {#if !live}
        <button class="button photo" type="button" disabled={busy} onclick={() => input?.click()}>{t(busy ? 'sync.looking' : 'sync.scan_photo')}</button>
      {/if}
      <button class="button secondary" type="button" onclick={() => dialog?.close()}>{t('sync.cancel')}</button>
    </div>
    <input class="sr-only" type="file" accept="image/*" capture="environment" bind:this={input} onchange={look} tabindex="-1" aria-hidden="true" />
  </div>
</dialog>

<style>
  dialog { width: min(480px, calc(100vw - 32px)); padding: 0; border: 0; border-radius: var(--rjp-radius-md); background: var(--bg); color: var(--text); }
  dialog::backdrop { background: rgb(0 0 0 / 0.6); }
  .inside { display: grid; gap: 16px; padding: 24px; }
  h2 { margin: 0; font-size: 1.5rem; }
  p { margin: 0; }
  p:empty { display: none; }
  /* As much as is searched: the square in the middle. */
  video { width: 100%; max-height: 60svh; aspect-ratio: 1; object-fit: cover; border-radius: var(--rjp-radius-md); background: #000; }
  .actions { display: flex; flex-wrap: wrap; gap: var(--rjp-spacing-sm); }
  @media (hover: hover) and (pointer: fine) { .photo { display: none; } }
</style>

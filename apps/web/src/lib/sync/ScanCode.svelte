<script lang="ts">
  // Takes a photo of a QR code with the phone. Only where there is a finger, and so most likely a camera at the back.
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { readQr } from './scan.ts';

  interface Props {
    /** False when this is not a code that can be used here. */
    onfound: (text: string) => boolean;
  }
  let { onfound }: Props = $props();
  const t = $derived(i18n.t);
  let input = $state<HTMLInputElement>();
  let busy = $state(false);
  let none = $state(false);

  async function look(event: Event & { currentTarget: HTMLInputElement }): Promise<void> {
    const file = event.currentTarget.files?.[0];
    event.currentTarget.value = '';
    if (!file) return;
    busy = true;
    none = false;
    const text = await readQr(file).catch(() => undefined);
    busy = false;
    none = text === undefined || !onfound(text);
  }
</script>

<div class="scan">
  <button class="button secondary" type="button" disabled={busy} onclick={() => input?.click()}>{t(busy ? 'sync.looking' : 'sync.scan')}</button>
  <input class="sr-only" type="file" accept="image/*" capture="environment" bind:this={input} onchange={look} tabindex="-1" aria-hidden="true" />
  <p role="alert">{none ? t('sync.scan_none') : ''}</p>
</div>

<style>
  .scan { display: none; }
  p { margin: 12px 0 0; }
  p:empty { display: none; }
  @media (pointer: coarse) { .scan { display: block; } }
</style>

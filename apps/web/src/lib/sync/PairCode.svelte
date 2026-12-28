<script lang="ts">
  // On the new device: a QR code for a device that syncs, and the wait for its answer.
  import { onMount } from 'svelte';
  import { renderSVG } from 'uqr';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import CodeShelf from './CodeShelf.svelte';
  import { newPair, pairLink, pairNames, waitForCode } from './pair.ts';

  let { onfound }: { onfound: (entropy: Uint8Array) => void } = $props();
  const t = $derived(i18n.t);

  let pair = $state.raw(newPair());
  let over = $state(false);
  let stop = new AbortController();
  // Always dark on white: not every camera reads the reverse.
  const qr = $derived(renderSVG(pairLink(pair.public), { border: 2, blackColor: '#2b1230', whiteColor: '#ffffff' }));

  async function show(): Promise<void> {
    over = false;
    const { signal } = stop;
    const entropy = await waitForCode(pair, signal).catch(() => undefined);
    if (signal.aborted) return;
    if (entropy) onfound(entropy);
    else over = true;
  }

  function again(): void {
    pair = newPair();
    void show();
  }

  onMount(() => {
    void show();
    return () => stop.abort();
  });
</script>

{#if over}
  <p>{t('sync.pair_over')}</p>
  <div><button class="button" type="button" onclick={again}>{t('sync.pair_again')}</button></div>
{:else}
  <p>{t('sync.pair_body')}</p>
  <div class="pair">
    <div class="qr" role="img" aria-label={t('sync.pair_qr')}>{@html qr}</div>
    <div class="same">
      <p>{t('sync.pair_same')}</p>
      <CodeShelf names={pairNames(pair.public)} label={t('sync.pair_names')} pair />
    </div>
  </div>
{/if}

<style>
  p { margin: 0; }
  .pair { display: grid; gap: 16px; max-width: 280px; }
  .same { display: grid; gap: 10px; align-content: start; }
  .qr { overflow: hidden; border-radius: var(--rjp-radius-md); background: #fff; }
  .qr :global(svg) { display: block; width: 100%; height: auto; }
  @media (min-width: 620px) { .pair { grid-template-columns: 280px 280px; max-width: none; gap: 24px; } }
</style>

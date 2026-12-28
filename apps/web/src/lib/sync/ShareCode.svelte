<script lang="ts">
  // On a device that syncs: giving the plant code to the new device of which the QR code was scanned.
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import CodeShelf from './CodeShelf.svelte';
  import { sync } from './index.svelte.ts';
  import { pairNames } from './pair.ts';
  import { errorText } from './texts.ts';

  interface Props {
    /** The public key of the new device. */
    of: Uint8Array;
    ondone: () => void;
  }
  let { of: key, ondone }: Props = $props();
  const t = $derived(i18n.t);
  let busy = $state(false);
  let done = $state(false);
  let problem = $state<string>();

  async function share(): Promise<void> {
    busy = true;
    problem = undefined;
    try {
      await sync.answer(key);
      done = true;
    } catch (e) {
      problem = errorText(t, e);
    } finally {
      busy = false;
    }
  }
</script>

<h1>{t('sync.share_heading')}</h1>
<div class="stack">
  {#if sync.status !== 'on' || !sync.kept || sync.attention === 'gone'}
    <p>{t('sync.share_off')}</p>
    <div class="actions"><button class="button secondary" type="button" onclick={ondone}>{t('sync.share_close')}</button></div>
  {:else if done}
    <p role="status">{t('sync.share_done')}</p>
    <div class="actions"><button class="button" type="button" onclick={ondone}>{t('sync.share_close')}</button></div>
  {:else}
    <p>{t('sync.share_body')}</p>
    <div class="names"><CodeShelf names={pairNames(key)} label={t('sync.pair_names')} pair /></div>
    <p>{t('sync.share_check')}</p>
    {#if problem}<p role="alert">{problem}</p>{/if}
    <div class="actions">
      <button class="button" type="button" disabled={busy} onclick={share}>{t(busy ? 'sync.looking' : 'sync.share_yes')}</button>
      <button class="button secondary" type="button" disabled={busy} onclick={ondone}>{t('sync.cancel')}</button>
    </div>
  {/if}
</div>

<style>
  .stack { display: grid; gap: 14px; }
  .stack p { margin: 0; }
  .names { max-width: 280px; }
  .actions { display: flex; flex-wrap: wrap; gap: var(--rjp-spacing-sm); }
</style>

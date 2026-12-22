<script lang="ts">
  import { Download, Share, X } from '@lucide/svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { installState } from './install.svelte.ts';

  const t = $derived(i18n.t);
</script>

{#if installState.offer}
  <aside class="hint" aria-labelledby="install-title">
    <div class="text">
      <strong id="install-title">{t('install.title')}</strong>
      {#if installState.offer === 'ios'}
        <p>{t('install.ios_before')} <Share size={16} aria-label={t('install.share')} /> {t('install.ios_after')}</p>
      {:else}
        <p>{t('install.body')}</p>
        <button class="button" type="button" onclick={() => installState.install()}>
          <Download size={20} aria-hidden="true" />{t('install.action')}
        </button>
      {/if}
    </div>
    <button class="close" type="button" onclick={() => installState.dismiss()} aria-label={t('install.dismiss')}>
      <X size={20} aria-hidden="true" />
    </button>
  </aside>
{/if}

<style>
  .hint { display: flex; align-items: flex-start; gap: var(--rjp-spacing-sm); max-width: 680px; margin-top: 40px; padding-top: 16px; border-top: 2px solid var(--text); }
  strong { font-family: var(--display); font-weight: 800; font-size: 1.5rem; line-height: 1; }
  .text { flex: 1; display: grid; gap: var(--rjp-spacing-xs); }
  .text p { margin: 0; }
  .text :global(svg) { vertical-align: text-bottom; }
  .button { justify-self: start; margin-top: 8px; }
  .close {
    display: inline-flex; align-items: center; justify-content: center; width: var(--tap); height: var(--tap); flex: none;
    border: 0; border-radius: var(--rjp-radius-md); background: transparent; color: var(--muted); cursor: pointer;
  }
</style>

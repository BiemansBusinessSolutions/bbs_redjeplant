<script lang="ts" module>
  export type ToastMessage = { text: string; undo?: () => void };
</script>

<script lang="ts">
  // What just happened, with an undo; or, without one, what went wrong.
  import ActionIcon from './ActionIcon.svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';

  let { message }: { message: ToastMessage | undefined } = $props();
</script>

{#if message}
  <div class="toast" role={message.undo ? 'status' : 'alert'}>
    <span>{message.text}</span>
    {#if message.undo}<button type="button" onclick={message.undo} aria-label={i18n.t('plants.undo')} title={i18n.t('plants.undo')}><ActionIcon name="undo" /></button>{/if}
  </div>
{/if}

<style>
  .toast {
    position: fixed; z-index: 11; left: 50%; bottom: calc(76px + env(safe-area-inset-bottom)); transform: translateX(-50%); width: min(92vw, 480px);
    display: flex; align-items: center; justify-content: space-between; gap: var(--rjp-spacing-md); min-height: 56px;
    padding: var(--rjp-spacing-xs) var(--rjp-spacing-md); border-radius: var(--rjp-radius-sm); background: var(--text); color: var(--bg);
    /* Keeps the edge visible over the dark ground of a shade plant. */
    outline: 2px solid var(--bg);
  }
  button { display: grid; place-items: center; flex: none; width: 48px; height: 48px; margin-right: -8px; border: 0; background: transparent; color: inherit; cursor: pointer; }
  button:focus-visible { outline-color: currentColor; }
  @media (min-width: 760px) { .toast { bottom: var(--rjp-spacing-lg); } }
</style>

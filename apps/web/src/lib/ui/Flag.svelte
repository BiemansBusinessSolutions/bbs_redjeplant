<script lang="ts">
  // A flag for a language. Drawn here: Windows has no flags among its emoji.
  import type { Language } from '#lib/i18n/index.svelte.ts';

  let { language }: { language: Language } = $props();
  const id = $props.id();
</script>

<svg viewBox="0 0 30 20" width="30" height="20" aria-hidden="true">
  {#if language === 'nl'}
    <path fill="#fff" d="M0 0h30v20H0z" /><path fill="#ae1c28" d="M0 0h30v6.67H0z" /><path fill="#21468b" d="M0 13.33h30V20H0z" />
  {:else if language === 'fr'}
    <path fill="#fff" d="M0 0h30v20H0z" /><path fill="#002654" d="M0 0h10v20H0z" /><path fill="#ce1126" d="M20 0h10v20H20z" />
  {:else if language === 'de'}
    <path d="M0 0h30v20H0z" /><path fill="#d00" d="M0 6.67h30V20H0z" /><path fill="#ffce00" d="M0 13.33h30V20H0z" />
  {:else}
    <clipPath {id}><path d="M15 10h15v10zv10H0zH0V0zV0h15z" /></clipPath>
    <path fill="#012169" d="M0 0h30v20H0z" />
    <path stroke="#fff" stroke-width="4" d="m0 0 30 20M30 0 0 20" />
    <path stroke="#c8102e" stroke-width="2.6" clip-path="url(#{id})" d="m0 0 30 20M30 0 0 20" />
    <path stroke="#fff" stroke-width="6.6" d="M15 0v20M0 10h30" /><path stroke="#c8102e" stroke-width="4" d="M15 0v20M0 10h30" />
  {/if}
</svg>

<style>
  svg { display: block; flex: none; border-radius: 4px; box-shadow: 0 0 0 1px var(--line); }
</style>

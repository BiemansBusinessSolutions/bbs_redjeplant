<script lang="ts">
  // A flag for a language. Drawn here: Windows has no flags among its emoji.
  // 36 by 24, so that every stripe is a whole number of pixels and its edges are sharp on any screen.
  import type { Language } from '#lib/i18n/index.svelte.ts';

  let { language }: { language: Language } = $props();
  const id = $props.id();
</script>

{#if language === 'en'}
  <!-- The official proportions: on a height of 30 the crosses are 10 and 6 wide, the diagonals 6 and 2. -->
  <svg viewBox="0 0 45 30" width="36" height="24" aria-hidden="true">
    <clipPath {id}><path d="M22.5 15H45v15zv15H0zH0V0zV0h22.5z" /></clipPath>
    <path fill="#012169" d="M0 0h45v30H0z" />
    <path stroke="#fff" stroke-width="6" d="m0 0 45 30M45 0 0 30" />
    <path stroke="#c8102e" stroke-width="4" clip-path="url(#{id})" d="m0 0 45 30M45 0 0 30" />
    <path stroke="#fff" stroke-width="10" d="M22.5 0v30M0 15h45" /><path stroke="#c8102e" stroke-width="6" d="M22.5 0v30M0 15h45" />
  </svg>
{:else}
  <svg viewBox="0 0 36 24" width="36" height="24" shape-rendering="crispEdges" aria-hidden="true">
    {#if language === 'nl'}
      <path fill="#ad1d25" d="M0 0h36v8H0z" /><path fill="#fff" d="M0 8h36v8H0z" /><path fill="#1e4785" d="M0 16h36v8H0z" />
    {:else if language === 'fr'}
      <path fill="#002654" d="M0 0h12v24H0z" /><path fill="#fff" d="M12 0h12v24H12z" /><path fill="#ce1126" d="M24 0h12v24H24z" />
    {:else}
      <path d="M0 0h36v8H0z" /><path fill="#d00" d="M0 8h36v8H0z" /><path fill="#ffce00" d="M0 16h36v8H0z" />
    {/if}
  </svg>
{/if}

<style>
  /* The line lies on the flag, so that white parts keep an edge on a white ground. */
  svg { display: block; flex: none; border-radius: 4px; outline: 1px solid rgb(0 0 0 / 0.16); outline-offset: -1px; }
</style>

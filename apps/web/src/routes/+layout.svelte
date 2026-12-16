<script lang="ts">
  import '../../../../shared/design-tokens/dist/tokens.css';
  import '#lib/ui/app.css';
  import TabBar from '#lib/ui/TabBar.svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';

  let { children } = $props();

  $effect(() => {
    document.documentElement.lang = i18n.language;
  });
</script>

<TabBar />
<main>
  {@render children()}
</main>

<style>
  main { max-width: 760px; margin: 0 auto; padding: var(--rjp-spacing-lg) var(--rjp-spacing-md) 96px; }
  @media (min-width: 760px) { main { padding-bottom: var(--rjp-spacing-xl); } }
</style>

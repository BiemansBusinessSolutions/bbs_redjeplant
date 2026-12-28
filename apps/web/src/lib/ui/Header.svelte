<script lang="ts">
  // The bar at the top: the name and the language. The menu is at the bottom (TabBar.svelte).
  import { page } from '$app/state';
  import Brand from '#lib/ui/Brand.svelte';
  import LanguageMenu from '#lib/ui/LanguageMenu.svelte';

  // The pages of one plant have their own colour, and the header takes it over.
  const stage = $derived(/^\/(species|plants)\/(?!.*\/photos$)/.test(page.url.pathname));
  // These two keep a drawing in view at the top themselves, and need the height.
  const away = $derived(/^\/costs|\/look$/.test(page.url.pathname));
  let y = $state(0);
</script>

<svelte:window bind:scrollY={y} />

<header class={{ stage, away, above: y > 4 && !away }}>
  <div class="bar">
    <Brand />
    <LanguageMenu />
  </div>
</header>

<style>
  header { position: sticky; top: 0; z-index: 9; background: var(--bg); transition: box-shadow 200ms; }
  .stage { background: var(--stage); }
  .away { position: relative; }
  .above { box-shadow: 0 1px 0 var(--line), 0 6px 18px rgb(0 0 0 / 0.1); }
  .bar { max-width: calc(var(--page) + 2 * var(--gutter)); height: var(--header); margin: 0 auto; padding: 8px var(--gutter); display: flex; align-items: center; justify-content: space-between; }
</style>

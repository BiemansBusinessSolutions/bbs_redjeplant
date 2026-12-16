<script lang="ts">
  import { Sprout } from '@lucide/svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
</script>

<svelte:head><title>{i18n.t('plants.title')} · {i18n.t('app.name')}</title></svelte:head>

<h1>{i18n.t('plants.title')}</h1>
<section class="card empty">
  <Sprout size={48} aria-hidden="true" />
  <h2>{i18n.t('plants.empty.title')}</h2>
  <p class="muted">{i18n.t('plants.empty.body')}</p>
  <a class="button" href="/search">{i18n.t('plants.empty.action')}</a>
</section>

<style>
  .empty { text-align: center; padding: var(--rjp-spacing-xl) var(--rjp-spacing-lg); color: var(--primary); }
  .empty h2, .empty p { color: var(--text); }
  .empty p { color: var(--muted); }
</style>

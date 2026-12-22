<script lang="ts">
  import { i18n } from '#lib/i18n/index.svelte.ts';
</script>

<a href="/" aria-label={i18n.t('nav.home')}>{i18n.t('app.name')}</a>

<style>
  a { display: inline-flex; align-items: center; min-height: var(--tap); color: var(--text); font-size: 1.4rem; font-weight: 800; letter-spacing: -0.03em; text-decoration: none; }
</style>

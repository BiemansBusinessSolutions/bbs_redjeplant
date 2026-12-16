<script lang="ts">
  import { i18n } from '#lib/i18n/index.svelte.ts';
</script>

<svelte:head><title>{i18n.t('search.title')} · {i18n.t('app.name')}</title></svelte:head>

<h1>{i18n.t('search.title')}</h1>
<p class="muted">{i18n.t('search.hint')}</p>

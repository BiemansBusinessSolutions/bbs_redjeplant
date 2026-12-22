<script lang="ts">
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import Finder from '#lib/search/Finder.svelte';
</script>

<svelte:head><title>{i18n.t('search.title')} · {i18n.t('app.name')}</title></svelte:head>

<Finder restore />

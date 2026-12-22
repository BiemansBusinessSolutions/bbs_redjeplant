<script lang="ts">
  import { page } from '$app/state';
  import { i18n } from '#lib/i18n/index.svelte.ts';
</script>

<div class="narrow">
<h1>{i18n.t('error.title')}</h1>
<p>{page.status === 404 ? i18n.t('error.not_found') : page.error?.message}</p>
<a class="button" href="/">{i18n.t('error.home')}</a>
</div>

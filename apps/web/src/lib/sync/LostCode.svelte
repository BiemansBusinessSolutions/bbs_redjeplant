<script lang="ts">
  // For who pays but no longer has the plant code: stopping works with the e-mail address of the payment.
  import { onMount } from 'svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { Pay } from './pay.ts';

  let url = $state<string>();
  onMount(() => {
    new Pay().price().then((p) => (url = p.manageUrl), () => {});
  });
</script>

{#if url}
  <p class="muted small">{i18n.t('pay.lost_code')} <a href={url} rel="noopener">{i18n.t('pay.lost_code_link')}</a></p>
{/if}

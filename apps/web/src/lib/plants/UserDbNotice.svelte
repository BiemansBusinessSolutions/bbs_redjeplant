<script lang="ts">
  // The user DB's state when it is not ready: loading, owned by another tab, unsupported or failed.
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { userDb } from '#lib/userdb/index.svelte.ts';
</script>

{#if userDb.status === 'other-tab'}
  <p class="card" role="status">{i18n.t('userdb.other_tab')}</p>
{:else if userDb.status === 'unsupported'}
  <p class="card" role="alert">{i18n.t('userdb.unsupported')}</p>
{:else if userDb.status === 'error'}
  <p class="card" role="alert">{i18n.t('userdb.error')}</p>
{:else if userDb.status !== 'ready'}
  <p class="muted" aria-live="polite">{i18n.t('userdb.loading')}</p>
{/if}

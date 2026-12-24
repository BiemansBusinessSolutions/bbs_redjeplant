<script lang="ts">
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { COMPANY_SITE, mailto, type LegalDetails } from './legal.ts';

  // `compact` is the footer: one line, with the company name as plain text.
  let { details, compact = false }: { details: LegalDetails; compact?: boolean } = $props();
  const t = $derived(i18n.t);
  const href = $derived(details.email ? mailto(details.email) : undefined);
</script>

<address class={{ compact }}>
  <strong>{#if compact}{details.name}{:else}<a class="name" href={COMPANY_SITE}>{details.name}</a>{/if}</strong>
  {#if details.kvk}<span>{t('legal.kvk')} {details.kvk}</span>{/if}
  {#if details.vat}<span>{t('legal.vat')} {details.vat}</span>{/if}
  {#if details.email}
    <span>{#if href}<a {href}>{details.email}</a>{:else}{details.email}{/if}</span>
  {/if}
</address>

<style>
  address { display: grid; font-style: normal; gap: 2px; }
  .name { color: inherit; text-decoration: none; }
  .compact { display: flex; flex-wrap: wrap; gap: 0 var(--rjp-spacing-md); }
</style>

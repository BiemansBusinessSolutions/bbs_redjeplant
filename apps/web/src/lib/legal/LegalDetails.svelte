<script lang="ts">
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { mailto, type LegalDetails } from './legal.ts';

  // `compact` is the footer: it leaves out the address, which only the About section shows (charter §3.5).
  let { details, compact = false }: { details: LegalDetails; compact?: boolean } = $props();
  const t = $derived(i18n.t);
  const href = $derived(details.email ? mailto(details.email) : undefined);
</script>

<address class={{ compact }}>
  <strong>{details.name}</strong>
  {#if details.address && !compact}{#each details.address as line, i (i)}<span>{line}</span>{/each}{/if}
  {#if details.kvk}<span>{t('legal.kvk')} {details.kvk}</span>{/if}
  {#if details.vat}<span>{t('legal.vat')} {details.vat}</span>{/if}
  {#if details.email}
    <span>{#if href}<a {href}>{details.email}</a>{:else}{details.email}{/if}</span>
  {/if}
</address>

<style>
  address { display: grid; font-style: normal; gap: 2px; }
  .compact { display: flex; flex-wrap: wrap; gap: 0 var(--rjp-spacing-md); }
</style>

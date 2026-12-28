<script lang="ts">
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { sync } from '#lib/sync/index.svelte.ts';
  import { Pay } from '#lib/sync/pay.ts';

  const t = $derived(i18n.t);

  // Persistent storage: whether the browser promised to keep our data.
  let persisted = $state<boolean | undefined>(undefined);
  $effect(() => {
    void navigator.storage?.persisted?.().then((p) => (persisted = p), () => {});
  });

  // Sync is offered when the server is set up for it.
  let syncOffered = $state(false);
  $effect(() => {
    void new Pay().price().then(() => (syncOffered = true), () => {});
  });

  const SOURCE_URL = 'https://github.com/BiemansBusinessSolutions/bbs_redjeplant';
  // The company's registration details are there, not here (charter §3.5).
  const COMPANY_SITE = 'https://biemansbusiness.solutions/';
</script>

<svelte:head><title>{t('settings.title')} · {t('app.name')}</title></svelte:head>

<div class="narrow">
<h1>{t('settings.title')}</h1>

{#if syncOffered || sync.status === 'on'}
<h2>{t('sync.title')}</h2>
<section class="stack">
  <p>{t(sync.attention ? `sync.notice_${sync.attention}` : sync.status === 'on' ? 'sync.heading' : 'sync.settings_off')}</p>
  <div class="actions"><a class="button secondary" href="/sync">{t(sync.status === 'on' ? 'sync.settings_manage' : 'sync.settings_open')}</a></div>
  {#if sync.status === 'off' && persisted === false}<p class="muted small">{t('storage.not_persisted')}</p>{/if}
</section>
{/if}

<h2>{t('settings.about')}</h2>
<section class="stack">
  <p>{t('settings.about.body')}</p>
  <p>{t('settings.about.why')}</p>
  {#if syncOffered || sync.status === 'on'}<p>{t('settings.about.sync')}</p>{/if}
  <p>{t('settings.about.code')}</p>
  <p class="small">{t('legal.licence')}</p>
  <p class="small links"><a href="/privacy.html" data-sveltekit-reload>{t('legal.privacy')}</a><a href={SOURCE_URL}>{t('legal.source')}</a></p>
</section>
<footer>{t('legal.line')} <a href={COMPANY_SITE}>Biemans Business Solutions</a></footer>
</div>

<style>
  h1 { margin-bottom: 28px; }
  h2 { margin: 44px 0 0; padding-bottom: 10px; border-bottom: 2px solid var(--text); }
  section { padding-top: 12px; }
  /* Fills the screen, so that the last line stands at the bottom of it. */
  .narrow { display: flex; flex-direction: column; min-height: calc(100svh - var(--header) - var(--main-top) - var(--menu) - 40px); }
  .links { display: flex; flex-wrap: wrap; gap: 4px 20px; }
  footer { margin-top: auto; padding-top: 56px; color: var(--muted); font-size: 0.72rem; text-align: center; text-wrap: balance; }
  footer a { color: inherit; text-decoration: none; white-space: nowrap; }
  .stack { display: grid; gap: 12px; }
  .stack p { margin: 0; }
  .actions { display: flex; flex-wrap: wrap; gap: var(--rjp-spacing-sm); }
</style>

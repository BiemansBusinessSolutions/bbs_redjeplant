<script lang="ts">
  import { Bell, BellOff } from '@lucide/svelte';
  import { i18n, LANGUAGES, type Language } from '#lib/i18n/index.svelte.ts';
  import LegalDetails from '#lib/legal/LegalDetails.svelte';
  import { legal } from '#lib/legal/legal.svelte.ts';
  import { notifier } from '#lib/pwa/notify.svelte.ts';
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

  let notifyBusy = $state(false);
  async function toggleNotify(on: boolean): Promise<void> {
    notifyBusy = true;
    try {
      if (on) await notifier.enable();
      else notifier.disable();
    } finally {
      notifyBusy = false;
    }
  }
</script>

<svelte:head><title>{t('settings.title')} · {t('app.name')}</title></svelte:head>

<div class="narrow">
<h1>{t('settings.title')}</h1>

<section>
  <fieldset>
    <legend>{t('settings.language')}</legend>
    {#each LANGUAGES as lang (lang)}
      <label>
        <input type="radio" name="language" value={lang} checked={i18n.language === lang}
          onchange={() => i18n.set(lang as Language)} />
        {t(`lang.${lang}`)}
      </label>
    {/each}
  </fieldset>
</section>

<h2>{t('notify.title')}</h2>
<section class="stack">
  {#if notifier.status === 'unsupported'}
    <p>{t('notify.unsupported')}</p>
  {:else if notifier.status === 'denied'}
    <p>{t('notify.denied')}</p>
  {:else}
    <label>
      <input type="checkbox" checked={notifier.status === 'on'} disabled={notifyBusy}
        onchange={(e) => toggleNotify(e.currentTarget.checked)} />
      {#if notifier.status === 'on'}<Bell size={20} aria-hidden="true" />{:else}<BellOff size={20} aria-hidden="true" />{/if}
      {t('notify.toggle')}
    </label>
    <p class="muted small">{t('notify.how')}</p>
  {/if}
</section>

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
  {#if legal.details}
    <div>
      <p class="muted small">{t('legal.made_by')}</p>
      <LegalDetails details={legal.details} />
    </div>
  {/if}
  <p class="small">{t('legal.licence')}</p>
</section>
</div>

<style>
  h1 { margin-bottom: 28px; }
  h2 { margin: 44px 0 0; padding-bottom: 10px; border-bottom: 2px solid var(--text); }
  section { padding-top: 12px; }
  fieldset { border: 0; margin: 0; padding: 0; }
  legend { width: 100%; padding: 0 0 10px; margin-bottom: 8px; border-bottom: 2px solid var(--text); font-weight: 800; font-size: 1.8rem; letter-spacing: -0.04em; line-height: 1; }
  label { display: flex; align-items: center; gap: 12px; min-height: var(--tap); cursor: pointer; }
  input[type='radio'], input[type='checkbox'] { width: 24px; height: 24px; margin: 0; accent-color: var(--primary); }
  .stack { display: grid; gap: 12px; }
  .stack p { margin: 0; }
  .actions { display: flex; flex-wrap: wrap; gap: var(--rjp-spacing-sm); }
</style>

<script lang="ts">
  import { Bell, BellOff, Download, Upload } from '@lucide/svelte';
  import { i18n, LANGUAGES, type Language } from '#lib/i18n/index.svelte.ts';
  import LegalDetails from '#lib/legal/LegalDetails.svelte';
  import { legal } from '#lib/legal/legal.svelte.ts';
  import { notifier } from '#lib/pwa/notify.svelte.ts';
  import { exportFileName } from '#lib/userdb/backup.ts';
  import { userDb } from '#lib/userdb/index.svelte.ts';
  import type { ImportResult } from '#lib/userdb/repo.ts';
  import { localDate } from '#lib/userdb/time.ts';

  const t = $derived(i18n.t);

  // Persistent storage: whether the browser promised to keep our data.
  let persisted = $state<boolean | undefined>(undefined);
  $effect(() => {
    void navigator.storage?.persisted?.().then((p) => (persisted = p), () => {});
  });

  // Backup.
  let backupError = $state(false);
  async function saveBackup(): Promise<void> {
    backupError = false;
    try {
      const data = await userDb.call('exportData');
      const url = URL.createObjectURL(new Blob([`${JSON.stringify(data, null, 1)}\n`], { type: 'application/json' }));
      const a = document.createElement('a');
      a.href = url;
      a.download = exportFileName(localDate());
      a.click();
      setTimeout(() => URL.revokeObjectURL(url), 10_000);
    } catch {
      backupError = true;
    }
  }

  // Restore: read the file, confirm, then merge.
  let pending = $state.raw<{ name: string; doc: unknown } | undefined>(undefined);
  let restoreResult = $state.raw<ImportResult | undefined>(undefined);
  let restoreError = $state<string | undefined>(undefined);
  let fileInput = $state<HTMLInputElement>();

  async function pick(event: Event & { currentTarget: HTMLInputElement }): Promise<void> {
    restoreResult = undefined;
    restoreError = undefined;
    const file = event.currentTarget.files?.[0];
    event.currentTarget.value = '';
    if (!file) return;
    try {
      pending = { name: file.name, doc: JSON.parse(await file.text()) as unknown };
    } catch {
      restoreError = t('backup.not_a_backup');
    }
  }

  async function restore(): Promise<void> {
    const p = pending;
    pending = undefined;
    if (!p) return;
    try {
      restoreResult = await userDb.call('importData', p.doc);
    } catch (e) {
      const message = e instanceof Error ? e.message : String(e);
      restoreError = /newer version/.test(message) ? t('backup.too_new') : t('backup.not_a_backup');
    }
  }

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

<h1>{t('settings.title')}</h1>

<section class="card">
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
<section class="card stack">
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
  {/if}
  <p class="muted small">{t('notify.how')}</p>
</section>

<h2>{t('backup.title')}</h2>
<section class="card stack">
  <p>{t('backup.body')}</p>
  {#if userDb.status !== 'ready'}
    <p class="muted">{t('backup.unavailable')}</p>
  {:else}
    <div class="actions">
      <button class="button" type="button" onclick={saveBackup}><Download size={20} aria-hidden="true" />{t('backup.save')}</button>
      <button class="button secondary" type="button" onclick={() => fileInput?.click()}>
        <Upload size={20} aria-hidden="true" />{t('backup.restore')}
      </button>
      <input class="sr-only" type="file" accept="application/json,.json" bind:this={fileInput} onchange={pick} tabindex="-1" aria-hidden="true" />
    </div>
    {#if backupError}<p role="alert">{t('plants.action_failed')}</p>{/if}
    {#if pending}
      <div class="confirm" role="alert">
        <p>{t('backup.confirm', { file: pending.name })}</p>
        <div class="actions">
          <button class="button" type="button" onclick={restore}>{t('backup.confirm_yes')}</button>
          <button class="button secondary" type="button" onclick={() => (pending = undefined)}>{t('plants.cancel')}</button>
        </div>
      </div>
    {/if}
    {#if restoreResult}
      <p role="status">{t('backup.restored', { added: restoreResult.inserted, updated: restoreResult.updated, skipped: restoreResult.skipped })}</p>
    {/if}
    {#if restoreError}<p role="alert">{restoreError}</p>{/if}
  {/if}
  <p class="muted small">
    {persisted === true ? t('storage.persisted') : t('storage.not_persisted')}
  </p>
</section>

<h2>{t('settings.about')}</h2>
<section class="card stack">
  <p>{t('settings.about.body')}</p>
  {#if legal.details}
    <div>
      <p class="muted small">{t('legal.made_by')}</p>
      <LegalDetails details={legal.details} />
    </div>
  {/if}
  <p class="small"><a href="https://github.com/BiemansBusinessSolutions/bbs_redjeplant">{t('legal.source')}</a> · {t('legal.licence')}</p>
</section>

<style>
  fieldset { border: 0; margin: 0; padding: 0; display: grid; gap: var(--rjp-spacing-sm); }
  legend { font-weight: 700; margin-bottom: var(--rjp-spacing-sm); }
  label { display: flex; align-items: center; gap: var(--rjp-spacing-sm); min-height: var(--tap); }
  input[type='radio'], input[type='checkbox'] { width: 22px; height: 22px; accent-color: var(--primary); }
  .stack { display: grid; gap: var(--rjp-spacing-sm); }
  .stack p { margin: 0; }
  .actions { display: flex; flex-wrap: wrap; gap: var(--rjp-spacing-sm); }
  .secondary { background: transparent; color: var(--text); border: 1px solid var(--line); }
  .confirm { display: grid; gap: var(--rjp-spacing-sm); padding-top: var(--rjp-spacing-sm); border-top: 1px solid var(--line); }
  .small { font-size: 0.85rem; }
</style>

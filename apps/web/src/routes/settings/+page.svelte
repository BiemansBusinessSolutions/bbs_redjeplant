<script lang="ts">
  import { Download, Upload } from '@lucide/svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { exportFileName } from '#lib/userdb/backup.ts';
  import { sync } from '#lib/sync/index.svelte.ts';
  import { Pay } from '#lib/sync/pay.ts';
  import { userDb } from '#lib/userdb/index.svelte.ts';
  import type { ImportResult } from '#lib/userdb/repo.ts';
  import { localDate } from '#lib/userdb/time.ts';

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
</section>
{/if}

<h2>{t('backup.title')}</h2>
<section class="stack">
  <p>{t(sync.status === 'on' ? 'backup.body_sync' : 'backup.body')}</p>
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
  {#if persisted !== true}<p class="muted small">{t('storage.not_persisted')}</p>{/if}
</section>

<h2>{t('settings.about')}</h2>
<section class="stack">
  <p>{t('settings.about.body')}</p>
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
  .confirm { display: grid; gap: 12px; padding: 16px; border-radius: var(--rjp-radius-sm); background: var(--surface); }
</style>

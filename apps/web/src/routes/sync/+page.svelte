<script lang="ts">
  // Sync: making or entering a plant code, paying, and everything after (shared/sync/SPEC.md).
  import { onDestroy, onMount } from 'svelte';
  import { afterNavigate, replaceState } from '$app/navigation';
  import { page } from '$app/state';
  import { renderSVG } from 'uqr';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import UserDbNotice from '#lib/plants/UserDbNotice.svelte';
  import { codeLink, codeWords, readCode } from '#lib/sync/code.ts';
  import { sync } from '#lib/sync/index.svelte.ts';
  import JoinCode from '#lib/sync/JoinCode.svelte';
  import Devices from '#lib/sync/Devices.svelte';
  import KeepCode from '#lib/sync/KeepCode.svelte';
  import { readPairLink } from '#lib/sync/pair.ts';
  import { money, Pay, PayError, type Price } from '#lib/sync/pay.ts';
  import ScanCode from '#lib/sync/ScanCode.svelte';
  import ShareCode from '#lib/sync/ShareCode.svelte';
  import Subscribe from '#lib/sync/Subscribe.svelte';
  import { errorText } from '#lib/sync/texts.ts';
  import IconButton from '#lib/ui/IconButton.svelte';
  import { userDb } from '#lib/userdb/index.svelte.ts';

  const t = $derived(i18n.t);

  let joining = $state(false);
  let link = $state('');
  /** The key of a new device whose QR code was scanned. */
  let newDevice = $state.raw<Uint8Array>();
  let paid = $state(false);
  let price = $state.raw<Price>();
  let forSale = $state(true);
  let shown = $state(false);
  let asking = $state<'replace' | 'stop' | 'delete'>();
  let busy = $state(false);
  let problem = $state<string>();

  function scanned(text: string): boolean {
    newDevice = readPairLink(text);
    return newDevice !== undefined;
  }

  // What a link brings must not stay in the address bar or the history.
  function openLink(): void {
    const hash = decodeURIComponent(location.hash.slice(1));
    if (!scanned(hash) && codeWords(hash).length > 1) {
      link = hash;
      joining = true;
    }
    if (location.hash || location.search) replaceState('/sync', {});
  }

  afterNavigate(() => {
    if (page.url.searchParams.get('paid') === '1') paid = true;
    openLink();
  });

  // Somebody saw why sync stopped here.
  onDestroy(() => void sync.seen());

  onMount(() => {
    new Pay().price().then((p) => (price = p), (e: unknown) => (forSale = !(e instanceof PayError && e.code === 'not_configured')));
  });

  const sub = $derived(sync.garden?.subscription);
  const last = $derived(sync.last && new Intl.DateTimeFormat(i18n.language, { day: 'numeric', month: 'long', hour: '2-digit', minute: '2-digit' }).format(sync.last));
  const status = $derived(
    sync.running ? t('sync.running')
    : sync.problem === 'offline' ? t('sync.offline')
    : sync.problem === 'full' ? t('sync.full')
    : sync.problem ? t('sync.failed')
    : last ? t('sync.updated', { when: last })
    : t('sync.never')
  );
  // Always dark on white: not every camera reads the reverse.
  const qr = $derived(shown && sync.entropy ? renderSVG(codeLink(sync.entropy), { border: 2, blackColor: '#2b1230', whiteColor: '#ffffff' }) : '');

  // The camera also finds this device's own code again.
  const sameCode = $derived.by(() => {
    const code = readCode(link);
    return code.ok && !!sync.entropy && codeLink(code.entropy) === codeLink(sync.entropy);
  });

  async function act(fn: () => Promise<void>): Promise<void> {
    busy = true;
    problem = undefined;
    try {
      await fn();
      asking = undefined;
      shown = false;
    } catch (e) {
      problem = errorText(t, e);
    } finally {
      busy = false;
    }
  }
</script>

<!-- A link that is opened while this page is there. -->
<svelte:window onhashchange={openLink} />
<svelte:head><title>{t('sync.title')} · {t('app.name')}</title></svelte:head>

{#snippet confirm(what: 'replace' | 'stop' | 'delete', yes: string, fn: () => Promise<void>)}
  <div class="confirm">
    <p>{t(`sync.${what}_confirm`)}</p>
    {#if problem}<p role="alert">{problem}</p>{/if}
    <div class="actions">
      <button class="button" type="button" disabled={busy} onclick={() => act(fn)}>{busy ? t('sync.looking') : yes}</button>
      <button class="button secondary" type="button" disabled={busy} onclick={() => (asking = problem = undefined)}>{t('sync.cancel')}</button>
    </div>
  </div>
{/snippet}

<div class="narrow">
  <IconButton class="back" look="quiet" href="/settings" icon="back" label={t('settings.title')} />

  {#if userDb.status !== 'ready' || sync.status === 'loading'}
    <h1>{t('sync.heading')}</h1>
    <UserDbNotice />
  {:else if newDevice}
    <ShareCode of={newDevice} ondone={() => (newDevice = undefined)} />
  {:else if joining && (sync.status === 'off' || sync.attention === 'gone')}
    {#key link}<JoinCode text={link} ondone={() => { joining = false; link = ''; }} oncancel={() => { joining = false; link = ''; }} />{/key}
  {:else if sync.status === 'off'}
    <h1>{t('sync.heading')}</h1>
    <div class="stack">
      {#if sync.removed}<p class="card">{t('sync.removed')}</p>{/if}
      <p class="lead">{t('sync.intro')}</p>
      {#if price}<p>{t('sync.price', { price: money(price, i18n.language) })} <a href="/costs">{t('sync.costs')}</a></p>{/if}
      {#if !forSale}<p>{t('pay.error.not_configured')}</p>{/if}
      <div class="actions">
        {#if forSale}<button class="button big" type="button" disabled={busy} onclick={() => act(() => sync.start())}>{busy ? t('sync.looking') : t('sync.start')}</button>{/if}
        <button class="button big secondary" type="button" disabled={busy} onclick={() => (joining = true)}>{t('sync.have_code')}</button>
      </div>
      {#if problem}<p role="alert">{problem}</p>{/if}
    </div>
  {:else if !sync.kept && sync.entropy}
    <h1>{t(sub?.state === 'active' ? 'sync.code_new_heading' : 'sync.code_heading')}</h1>
    <div class="stack">
      <p class="lead">{t('sync.code_body')}</p>
      <KeepCode entropy={sync.entropy} />
      <p>{t('sync.secret')}</p>
      <div class="actions">
        <button class="button big" type="button" disabled={busy} onclick={() => act(() => sync.keep())}>{t('sync.kept')}</button>
        {#if sub && sub.state === 'none'}<button class="button big secondary" type="button" disabled={busy} onclick={() => act(() => sync.delete())}>{t('sync.cancel')}</button>{/if}
      </div>
      {#if problem}<p role="alert">{problem}</p>{/if}
    </div>
  {:else}
    <h1>{t('sync.heading')}</h1>
    {#if joining && sameCode}<p class="card" role="status">{t('sync.join_same')}</p>
    {:else if joining}<p class="card" role="alert">{t('sync.join_busy_other')}</p>{/if}

    {#if sync.attention === 'gone'}
      <div class="card stack">
        <p role="alert">{t('sync.gone')}</p>
        <div class="actions"><button class="button" type="button" onclick={() => (joining = true)}>{t('sync.gone_enter')}</button></div>
      </div>
    {:else}
      {#if sub?.state === 'active'}
        <div class="status">
          <p role="status">{status}</p>
          <IconButton icon="refresh" label={t('sync.now')} disabled={sync.running} onclick={() => sync.sync()} />
        </div>
      {:else if !sub}
        <p role="status">{status}</p>
      {/if}

      {#if sub && sync.token}
        <h2>{t('sync.subscription')}</h2>
        <section class="stack">
          {#key sync.token}<Subscribe token={sync.token} subscription={sub} {paid} onchange={(s) => sync.paid(s)} />{/key}
          <p class="muted small">{t('sync.support', { ref: sync.garden!.billing_ref })}</p>
        </section>
      {/if}

      {#if sync.devices.length}
        <h2>{t('sync.devices_heading')}</h2>
        <section><Devices /></section>
      {/if}

      {#if sub?.state !== 'none'}
      <h2>{t('sync.device_heading')}</h2>
      <section class="stack">
        <p>{t('sync.device_body')}</p>
        <ScanCode onfound={scanned} />
        <div class="actions"><button class="button" type="button" aria-expanded={shown} onclick={() => (shown = !shown)}>{t(shown ? 'sync.hide' : 'sync.show')}</button></div>
        {#if shown && sync.entropy}
          <div class="qr" role="img" aria-label={t('sync.qr')}>{@html qr}</div>
          <KeepCode entropy={sync.entropy} />
          <p>{t('sync.secret')}</p>
        {/if}
      </section>
      {/if}

      {#if sub?.state === 'active'}
        <h2>{t('sync.replace_heading')}</h2>
        <section class="stack">
          <p>{t('sync.replace_body')}</p>
          {#if asking === 'replace'}
            {@render confirm('replace', t('sync.replace'), () => sync.replace())}
          {:else}
            <div class="actions"><button class="button secondary" type="button" disabled={busy} onclick={() => { asking = 'replace'; problem = undefined; }}>{t('sync.replace')}</button></div>
          {/if}
        </section>
      {/if}
    {/if}

    <h2>{t('sync.stop_heading')}</h2>
    <section class="stack">
      {#if asking === 'stop'}
        {@render confirm('stop', t('sync.stop_yes'), () => sync.stop())}
      {:else if asking === 'delete'}
        {@render confirm('delete', t('sync.delete_yes'), () => sync.delete())}
      {:else}
        <div class="actions">
          <button class="button secondary" type="button" disabled={busy} onclick={() => { asking = 'stop'; problem = undefined; }}>{t('sync.stop')}</button>
          {#if sync.attention !== 'gone'}<button class="button secondary" type="button" disabled={busy} onclick={() => { asking = 'delete'; problem = undefined; }}>{t('sync.delete')}</button>{/if}
        </div>
      {/if}
    </section>
  {/if}
</div>

<style>
  h1 { margin-top: 8px; margin-bottom: 20px; }
  h2 { margin: 44px 0 0; padding-bottom: 10px; border-bottom: 2px solid var(--text); }
  section { padding-top: 14px; }
  .stack { display: grid; gap: 14px; }
  .stack > p, .stack :global(> p) { margin: 0; }
  .lead { font-size: 1.12rem; }
  .actions { display: flex; flex-wrap: wrap; gap: var(--rjp-spacing-sm); }
  .confirm { display: grid; gap: 12px; padding: 16px; border-radius: var(--rjp-radius-sm); background: var(--surface); }
  .confirm p { margin: 0; }
  .status { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px; }
  .status p { margin: 0; font-size: 1.12rem; }
  .qr { width: min(100%, 280px); overflow: hidden; border-radius: var(--rjp-radius-md); background: #fff; }
  .qr :global(svg) { display: block; width: 100%; height: auto; }
</style>

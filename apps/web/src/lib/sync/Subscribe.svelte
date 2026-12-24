<script lang="ts">
  // Paying for sync, and everything after: changing it, stopping, and the legal right to change your mind.
  import { onMount } from 'svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { money, Pay, PayError, view, type Price, type Subscription } from './pay.ts';

  interface Props {
    /** The bearer token of the garden. Use {#key} when the garden can change. */
    token: string;
    subscription: Subscription;
    /** The page was opened by Stripe after a payment (`/sync?paid=1`). */
    paid?: boolean;
    onchange: (subscription: Subscription) => void;
  }
  let { token, subscription, paid = false, onchange }: Props = $props();

  const t = $derived(i18n.t);
  const pay = new Pay();
  const shown = $derived(view(subscription));

  let price = $state.raw<Price>();
  let withdrawUntil = $state<string | null>(null);
  let waiting = $state(false);
  let notYet = $state(false);
  let busy = $state(false);
  let error = $state<string>();
  let confirming = $state(false);
  let withdrawnAt = $state<string>();

  const date = (iso: string | null, options: Intl.DateTimeFormatOptions = {}): string =>
    iso === null ? '' : new Intl.DateTimeFormat(i18n.language, { day: 'numeric', month: 'long', year: 'numeric', ...options }).format(new Date(iso));
  // The right ends at midnight UTC, so the last day is the one before.
  const lastDay = $derived(withdrawUntil === null ? '' : date(new Date(Date.parse(withdrawUntil) - 1).toISOString(), { timeZone: 'UTC' }));

  const gone = new AbortController();
  onMount(() => {
    if (shown === 'offer' || shown === 'running' || shown === 'ending') void loadPrice();
    if (paid && subscription.state !== 'active') void settle();
    else if (subscription.provider === 'stripe' && subscription.state === 'active') void refresh();
    return () => gone.abort();
  });

  async function loadPrice(): Promise<void> {
    error = undefined;
    try {
      price = await pay.price();
    } catch (e) {
      error = message(e);
    }
  }

  async function refresh(): Promise<void> {
    try {
      const state = await pay.refresh(token);
      withdrawUntil = state.withdrawUntil;
      if (!gone.signal.aborted) onchange(state.subscription);
    } catch {
      // What the page already shows stays.
    }
  }

  async function settle(): Promise<void> {
    waiting = true;
    notYet = false;
    try {
      const state = await pay.settled(token, undefined, gone.signal);
      withdrawUntil = state.withdrawUntil;
      notYet = state.subscription.state !== 'active';
      if (!gone.signal.aborted) onchange(state.subscription);
    } catch {
      notYet = true;
    } finally {
      waiting = false;
    }
  }

  async function open(page: 'checkout' | 'portal'): Promise<void> {
    busy = true;
    error = undefined;
    try {
      location.assign(await pay[page](token, i18n.language));
      // Stays busy until the page of Stripe is there.
    } catch (e) {
      busy = false;
      // Paid on another device in the meantime: show that.
      if (e instanceof PayError && e.code === 'has_subscription') await refresh();
      else error = message(e);
    }
  }

  async function withdraw(): Promise<void> {
    busy = true;
    error = undefined;
    try {
      const done = await pay.withdraw(token);
      withdrawnAt = done.at;
      withdrawUntil = null;
      confirming = false;
      onchange(done.subscription);
    } catch (e) {
      error = message(e);
    } finally {
      busy = false;
    }
  }

  function message(e: unknown): string {
    const code = e instanceof PayError ? e.code : 'offline';
    if (code === 'not_configured') return t('pay.error.not_configured');
    if (code === 'too_late') return t('pay.error.too_late');
    return t('pay.error.failed');
  }
</script>

<!-- Back from the page of Stripe with the back button: the browser may show this page as it was left. -->
<svelte:window onpageshow={(e) => { if (e.persisted) busy = false; }} />

<div class="stack">
  {#if withdrawnAt}
    <p role="status">{t('pay.withdrawn', { when: date(withdrawnAt, { hour: '2-digit', minute: '2-digit' }) })}</p>
  {:else if waiting}
    <p role="status">{t('pay.waiting')}</p>
  {:else if notYet && shown === 'offer'}
    <p role="status">{t('pay.not_yet')}</p>
    <div class="actions"><button class="button" type="button" onclick={settle}>{t('pay.check_again')}</button></div>
  {:else if shown === 'offer'}
    {#if subscription.state === 'active'}
      <p>{t('pay.gift', { date: date(subscription.until) })}</p>
    {:else if subscription.state === 'lapsed'}
      <p>{t('pay.lapsed', { date: date(subscription.until), kept: date(subscription.kept_until) })}</p>
    {/if}
    {#if price}
      <p>{t('pay.offer', { price: money(price, i18n.language) })} <a href="/costs">{t('pay.costs')}</a></p>
      <div class="actions">
        <button class="button" type="button" disabled={busy} onclick={() => open('checkout')}>{t('pay.subscribe', { price: money(price, i18n.language) })}</button>
      </div>
      <p class="muted small">{t('pay.terms')}</p>
    {/if}
  {:else if shown === 'elsewhere'}
    <p>{t(`pay.${subscription.provider}`)}</p>
    <p>
      <a href={subscription.provider === 'google' ? 'https://play.google.com/store/account/subscriptions' : 'https://apps.apple.com/account/subscriptions'}
        rel="noopener">{t('pay.manage')}</a>
    </p>
  {:else}
    {#if shown === 'running'}
      <p>{price ? t('pay.running', { price: money(price, i18n.language) }) : t('pay.running_plain')}</p>
    {:else if shown === 'ending'}
      <p>{t('pay.ending', { date: date(subscription.until) })}</p>
    {:else}
      <p>{t('pay.late', { kept: date(subscription.kept_until) })}</p>
    {/if}
    <div class="actions">
      <button class="button secondary" type="button" disabled={busy} onclick={() => open('portal')}>{t('pay.manage')}</button>
    </div>
    <p class="muted small">{t('pay.manage_how')}</p>

    {#if withdrawUntil}
      {#if confirming}
        <div class="confirm">
          <p>{t('pay.withdraw_confirm')}</p>
          <div class="actions">
            <button class="button" type="button" disabled={busy} onclick={withdraw}>{t('pay.withdraw_yes')}</button>
            <button class="button secondary" type="button" disabled={busy} onclick={() => (confirming = false)}>{t('plants.cancel')}</button>
          </div>
        </div>
      {:else}
        <p class="small">
          {t('pay.withdraw_until', { date: lastDay })}
          <button class="link" type="button" onclick={() => (confirming = true)}>{t('pay.withdraw')}</button>
        </p>
      {/if}
    {/if}
  {/if}

  {#if error}
    <p role="alert">{error}</p>
    {#if shown === 'offer' && !price && error !== t('pay.error.not_configured')}
      <div class="actions"><button class="button secondary" type="button" onclick={loadPrice}>{t('pay.try_again')}</button></div>
    {/if}
  {/if}
</div>

<style>
  .stack { display: grid; gap: 12px; }
  .stack p { margin: 0; }
  .actions { display: flex; flex-wrap: wrap; gap: var(--rjp-spacing-sm); }
  .confirm { display: grid; gap: 12px; padding: 16px; border-radius: var(--rjp-radius-sm); background: var(--surface); }
  .link { min-height: var(--tap); padding: 0; border: 0; background: none; color: var(--primary); font: inherit; text-decoration: underline; text-underline-offset: 0.18em; cursor: pointer; }
</style>

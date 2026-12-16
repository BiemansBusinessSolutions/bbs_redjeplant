<script lang="ts">
  import { untrack } from 'svelte';
  import '../../../../shared/design-tokens/dist/tokens.css';
  import '#lib/ui/app.css';
  import TabBar from '#lib/ui/TabBar.svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import LegalDetails from '#lib/legal/LegalDetails.svelte';
  import { legal } from '#lib/legal/legal.svelte.ts';
  import { notifier } from '#lib/pwa/notify.svelte.ts';
  import '#lib/pwa/install.svelte.ts';
  import { userDb } from '#lib/userdb/index.svelte.ts';

  let { children } = $props();
  const SOURCE_URL = 'https://github.com/BiemansBusinessSolutions/bbs_redjeplant';

  $effect(() => {
    document.documentElement.lang = i18n.language;
  });

  // Open the user DB (or learn that another tab owns it) as soon as the app starts.
  $effect(() => {
    void userDb.start();
    legal.load();
  });

  // Reminder notifications, while the app runs (see notify.svelte.ts).
  $effect(() => {
    if (userDb.status !== 'ready') return;
    return untrack(() =>
      notifier.watch(
        () => userDb.call('listReminders'),
        (count) => ({ title: i18n.t('app.name'), body: i18n.t('notify.body', { count }) })
      )
    );
  });
</script>

<TabBar />
<main>
  {@render children()}
</main>
<footer>
  {#if legal.details}<LegalDetails details={legal.details} compact />{/if}
  <p><a href={SOURCE_URL}>{i18n.t('legal.source')}</a></p>
</footer>

<style>
  main { max-width: 760px; margin: 0 auto; padding: var(--rjp-spacing-lg) var(--rjp-spacing-md) var(--rjp-spacing-xl); }
  footer {
    max-width: 760px; margin: 0 auto; padding: var(--rjp-spacing-md) var(--rjp-spacing-md) 96px;
    border-top: 1px solid var(--line); color: var(--muted); font-size: 0.8rem; text-align: center;
  }
  footer p { margin: var(--rjp-spacing-xs) 0 0; }
  footer a { color: inherit; }
  @media (min-width: 760px) { footer { padding-bottom: var(--rjp-spacing-xl); } }
</style>

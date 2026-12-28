<script lang="ts">
  import { untrack } from 'svelte';
  import '../../../../shared/design-tokens/dist/tokens.css';
  import '#lib/ui/fonts.css';
  import '#lib/ui/app.css';
  import { afterNavigate } from '$app/navigation';
  import { countSteps } from '#lib/ui/back.svelte.ts';
  import Header from '#lib/ui/Header.svelte';
  import TabBar from '#lib/ui/TabBar.svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import '#lib/pwa/install.svelte.ts';
  import { sync } from '#lib/sync/index.svelte.ts';
  import { userDb } from '#lib/userdb/index.svelte.ts';

  let { children } = $props();

  afterNavigate(countSteps);

  $effect(() => {
    document.documentElement.lang = i18n.language;
  });

  // Open the user DB (or learn that another tab owns it) as soon as the app starts.
  $effect(() => {
    void userDb.start();
  });

  // Sync, for who uses it: when the app opens or comes back, and shortly after a change.
  $effect(() => {
    if (userDb.status !== 'ready') return;
    let stop: (() => void) | undefined;
    let gone = false;
    void untrack(() => sync.load()).then(() => {
      if (!gone) stop = sync.watch();
    });
    return () => {
      gone = true;
      stop?.();
    };
  });
  $effect(() => {
    if (userDb.otherTabs > 0) untrack(() => void sync.refresh().catch(() => {}));
  });
  $effect(() => {
    if (userDb.ownChanges > 0) untrack(() => sync.soon());
  });
</script>

<Header />
<main>
  {@render children()}
</main>
<TabBar />

<style>
  main { max-width: calc(var(--page) + 2 * var(--gutter)); margin: 0 auto; padding: var(--main-top) var(--gutter) calc(var(--menu) + 40px); }
</style>

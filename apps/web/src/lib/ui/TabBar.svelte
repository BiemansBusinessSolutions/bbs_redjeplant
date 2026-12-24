<script lang="ts">
  // The header: wordmark plus main menu. On phones the menu sits at the bottom, within reach of a thumb.
  import { page } from '$app/state';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { lastQuery } from '#lib/search/lastQuery.svelte.ts';
  import ActionIcon from '#lib/ui/ActionIcon.svelte';
  import Brand from '#lib/ui/Brand.svelte';

  const tabs = [
    { href: () => '/', key: 'nav.plants', icon: 'plants', match: (p: string) => p === '/' || p.startsWith('/plants') },
    { href: () => lastQuery.href, key: 'nav.search', icon: 'guide', match: (p: string) => p.startsWith('/search') || p.startsWith('/species') },
    { href: () => '/settings', key: 'nav.settings', icon: 'settings', match: (p: string) => p.startsWith('/settings') || p.startsWith('/sync') }
  ] as const;
  // The pages of one plant have their own colour, and the header takes it over.
  const stage = $derived(/^\/(species|plants)\//.test(page.url.pathname));
</script>

<header class={{ stage }}>
  <div class="bar">
    <Brand />
    <nav aria-label={i18n.t('nav.main')}>
      {#each tabs as tab (tab.key)}
        <a href={tab.href()} aria-current={tab.match(page.url.pathname) ? 'page' : undefined} aria-label={i18n.t(tab.key)}><ActionIcon name={tab.icon} /><span>{i18n.t(tab.key)}</span></a>
      {/each}
    </nav>
  </div>
</header>

<style>
  .stage { background: var(--stage); }
  .bar { max-width: calc(var(--page) + 2 * var(--gutter)); margin: 0 auto; padding: 8px var(--gutter); display: flex; align-items: center; justify-content: space-between; }
  nav { position: fixed; inset: auto 0 0 0; z-index: 10; display: flex; padding: 8px 8px calc(8px + env(safe-area-inset-bottom)); background: var(--surface); }
  nav a {
    flex: 1; display: flex; align-items: center; justify-content: center; gap: 8px; min-height: 48px; border-radius: var(--rjp-radius-md);
    color: var(--text); text-decoration: none; font-size: 0.98rem; font-weight: 600; white-space: nowrap;
  }
  nav a[aria-current='page'] { background: var(--bg); font-weight: 700; }
  @media (max-width: 759px) { nav span { display: none; } }
  @media (min-width: 760px) {
    .bar { padding-block: 18px; }
    nav { position: static; gap: 30px; padding: 0; background: none; }
    nav a { flex: none; min-height: var(--tap); border-radius: 0; font-size: 1.05rem; }
    nav a:hover { text-decoration: underline; text-underline-offset: 6px; }
    nav a[aria-current='page'] { background: none; font-weight: 600; text-decoration: underline; text-decoration-color: var(--brand); text-decoration-thickness: 3px; text-underline-offset: 8px; }
  }
</style>

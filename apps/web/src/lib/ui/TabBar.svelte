<script lang="ts">
  // The main menu, at the bottom of every page: within reach of a thumb on a phone, a floating bar on a wide screen.
  // Icon and word together, since these three places are what people look for.
  import { page } from '$app/state';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { lastQuery } from '#lib/search/lastQuery.svelte.ts';
  import ActionIcon from '#lib/ui/ActionIcon.svelte';

  const tabs = [
    { href: () => '/', key: 'nav.plants', icon: 'plants', match: (p: string) => p === '/' || p.startsWith('/plants') },
    { href: () => lastQuery.href, key: 'nav.search', icon: 'guide', match: (p: string) => p.startsWith('/search') || p.startsWith('/species') },
    { href: () => '/settings', key: 'nav.settings', icon: 'settings', match: (p: string) => p.startsWith('/settings') || p.startsWith('/sync') }
  ] as const;
</script>

<nav aria-label={i18n.t('nav.main')}>
  {#each tabs as tab (tab.key)}
    <a href={tab.href()} aria-current={tab.match(page.url.pathname) ? 'page' : undefined}><span class="icon"><ActionIcon name={tab.icon} /></span>{i18n.t(tab.key)}</a>
  {/each}
</nav>

<style>
  nav {
    position: fixed; inset: auto 0 0; z-index: 10; display: flex; height: var(--menu); padding: 5px 8px calc(5px + env(safe-area-inset-bottom));
    background: var(--surface); box-shadow: 0 -1px 0 var(--line);
  }
  a {
    flex: 1; min-width: 0; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 2px;
    border-radius: var(--rjp-radius-md); color: var(--text); font-size: 0.78rem; font-weight: 600; line-height: 1.2; text-decoration: none; white-space: nowrap;
  }
  .icon { display: grid; place-items: center; width: 60px; height: 32px; border-radius: 16px; }
  a[aria-current='page'] { font-weight: 800; }
  a[aria-current='page'] .icon { background: var(--text); color: var(--surface); }
  a:focus-visible { outline-offset: -3px; }
  @media (min-width: 760px) {
    nav {
      inset: auto auto calc(16px + env(safe-area-inset-bottom)) 50%; translate: -50% 0; gap: 4px; height: 64px; padding: 6px; border-radius: 22px;
      box-shadow: 0 0 0 1px var(--line), 0 10px 30px rgb(0 0 0 / 0.18);
    }
    a { flex-direction: row; gap: 10px; padding: 0 22px; border-radius: 16px; font-size: 1.05rem; }
    .icon { width: auto; }
    a:not([aria-current]):hover { background: color-mix(in srgb, var(--text) 10%, transparent); }
    a[aria-current='page'] { background: var(--text); color: var(--surface); font-weight: 700; }
    a[aria-current='page'] .icon { background: none; }
  }
</style>

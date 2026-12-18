<script lang="ts">
  import { page } from '$app/state';
  import { Leaf, Search, Settings } from '@lucide/svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { lastQuery } from '#lib/search/lastQuery.svelte.ts';

  const tabs = [
    { href: () => '/', key: 'nav.plants', icon: Leaf, match: (p: string) => p === '/' || p.startsWith('/plants') },
    { href: () => lastQuery.href, key: 'nav.search', icon: Search, match: (p: string) => p.startsWith('/search') || p.startsWith('/species') },
    { href: () => '/settings', key: 'nav.settings', icon: Settings, match: (p: string) => p.startsWith('/settings') }
  ];
</script>

<nav aria-label={i18n.t('nav.main')}>
  {#each tabs as tab (tab.key)}
    {@const active = tab.match(page.url.pathname)}
    <a href={tab.href()} aria-current={active ? 'page' : undefined}>
      <tab.icon size={24} aria-hidden="true" />
      <span>{i18n.t(tab.key)}</span>
    </a>
  {/each}
</nav>

<style>
  nav {
    position: fixed; inset: auto 0 0 0; display: flex; justify-content: space-around;
    background: var(--surface); border-top: 1px solid var(--line);
    padding-bottom: env(safe-area-inset-bottom);
  }
  a {
    flex: 1; display: flex; flex-direction: column; align-items: center; gap: 2px;
    min-height: 56px; padding: 6px 4px; color: var(--muted); text-decoration: none; font-size: 0.8rem;
  }
  a[aria-current='page'] { color: var(--primary); font-weight: 700; }
  @media (min-width: 760px) {
    nav { position: sticky; inset: 0 0 auto 0; justify-content: center; gap: var(--rjp-spacing-lg); border: 0; border-bottom: 1px solid var(--line); }
    a { flex: 0 0 auto; flex-direction: row; gap: var(--rjp-spacing-sm); padding: 0 var(--rjp-spacing-md); font-size: 1rem; }
  }
</style>

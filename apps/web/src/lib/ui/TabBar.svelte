<script lang="ts">
  // The header: wordmark plus main menu. On phones the menu sits at the bottom, within reach of a thumb.
  import { page } from '$app/state';
  import { Search, Settings } from '@lucide/svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { lastQuery } from '#lib/search/lastQuery.svelte.ts';
  import Brand from '#lib/ui/Brand.svelte';
  import LabelIcon from '#lib/ui/LabelIcon.svelte';

  const tabs = [
    { href: () => '/', key: 'nav.plants', icon: LabelIcon, match: (p: string) => p === '/' || p.startsWith('/plants') },
    { href: () => lastQuery.href, key: 'nav.search', icon: Search, match: (p: string) => p.startsWith('/search') || p.startsWith('/species') },
    { href: () => '/settings', key: 'nav.settings', icon: Settings, match: (p: string) => p.startsWith('/settings') }
  ];
</script>

<header class="on-field">
  <div class="bar">
    <Brand />
    <nav aria-label={i18n.t('nav.main')}>
      {#each tabs as tab (tab.key)}
        {@const active = tab.match(page.url.pathname)}
        <a href={tab.href()} aria-current={active ? 'page' : undefined}>
          <tab.icon size={24} aria-hidden="true" />
          <span>{i18n.t(tab.key)}</span>
        </a>
      {/each}
    </nav>
  </div>
</header>

<style>
  header { background: var(--field); color: var(--on-field); }
  .bar { max-width: calc(var(--page) + 2 * var(--gutter)); margin: 0 auto; padding: 8px var(--gutter); display: flex; align-items: center; justify-content: space-between; }
  nav {
    position: fixed; inset: auto 0 0 0; z-index: 10; display: flex; background: var(--field);
    border-top: 1px solid color-mix(in srgb, var(--on-field) 18%, transparent); padding-bottom: env(safe-area-inset-bottom);
  }
  a {
    flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 2px;
    min-height: 60px; padding: 6px 4px; color: var(--on-field-muted); text-decoration: none; font-size: 0.82rem; font-weight: 600;
  }
  a:hover { color: var(--on-field); }
  a[aria-current='page'] { color: var(--brand); }
  @media (min-width: 760px) {
    .bar { padding-block: 14px; }
    nav { position: static; gap: var(--rjp-spacing-lg); border: 0; padding: 0; background: none; }
    a { flex: none; min-height: var(--tap); padding: 0; font-size: 1rem; }
    a :global(svg) { display: none; }
    a[aria-current='page'] { color: var(--on-field); text-decoration: underline; text-decoration-color: var(--brand); text-decoration-thickness: 3px; text-underline-offset: 8px; }
  }
</style>

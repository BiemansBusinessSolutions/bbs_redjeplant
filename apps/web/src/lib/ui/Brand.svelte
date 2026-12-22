<script lang="ts">
  // The wordmark: a plant label on its stake, then the name in the label's own type.
  import { i18n } from '#lib/i18n/index.svelte.ts';
</script>

<a class="brand" href="/" aria-label={i18n.t('nav.home')}>
  <svg viewBox="0 0 32 44" width="25" height="34" aria-hidden="true">
    <path fill="var(--brand)" d="M3.5 0h25A3.5 3.5 0 0 1 32 3.5v20a3.5 3.5 0 0 1-3.5 3.5H22l-3.8 17h-4.4L10 27H3.5A3.5 3.5 0 0 1 0 23.5v-20A3.5 3.5 0 0 1 3.5 0Z" />
    <path fill="var(--field)" transform="translate(0 -1.6)" d="M14.4 25v-7.2C8.8 17.8 5.5 14.6 5.5 9.3c5.3 0 8.7 2.6 9.7 7 .9-6 4.6-10 11.3-10.7.2 7.4-3.3 12-8.9 12.5V25Z" />
  </svg>
  <span>{i18n.t('app.name')}</span>
</a>

<style>
  .brand { display: inline-flex; align-items: center; gap: 10px; min-height: var(--tap); color: var(--on-field); text-decoration: none; }
  span { font-family: var(--display); font-weight: 800; font-size: 1.75rem; line-height: 1; }
</style>

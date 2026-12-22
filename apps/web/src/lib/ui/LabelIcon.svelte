<script lang="ts">
  // A plant label on its stake, for "My plants" in the tab bar; same props as a Lucide icon.
  let { size = 24, 'aria-hidden': hidden }: { size?: number; 'aria-hidden'?: 'true' } = $props();
</script>

<svg viewBox="0 0 24 24" width={size} height={size} aria-hidden={hidden} fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round">
  <path d="M4 2h16a1 1 0 0 1 1 1v11a1 1 0 0 1-1 1h-4.5l-2 7h-3l-2-7H4a1 1 0 0 1-1-1V3a1 1 0 0 1 1-1Z" />
</svg>

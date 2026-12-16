<script lang="ts">
  // A square species thumbnail for lists; a neutral placeholder when there is no photo (or it fails to load).
  import { Sprout } from '@lucide/svelte';

  let { src, size = 64 }: { src?: string; size?: number } = $props();
  let failed = $state(false);
  $effect(() => {
    void src;
    failed = false;
  });
</script>

<span class="thumb" style:width="{size}px" style:height="{size}px">
  {#if src && !failed}
    <img {src} alt="" width={size} height={size} loading="lazy" decoding="async" onerror={() => (failed = true)} />
  {:else}
    <Sprout size={Math.round(size * 0.45)} aria-hidden="true" />
  {/if}
</span>

<style>
  .thumb {
    flex: none; display: grid; place-items: center; overflow: hidden; border-radius: var(--rjp-radius-md);
    background: color-mix(in srgb, var(--primary) 10%, var(--surface)); color: var(--muted);
  }
  img { width: 100%; height: 100%; object-fit: cover; display: block; }
</style>

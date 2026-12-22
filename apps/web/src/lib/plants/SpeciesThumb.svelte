<script lang="ts">
  // A square species thumbnail that fills its container (or is `size` px); a plain label when there is no
  // photo (or it fails to load).
  import LabelIcon from '#lib/ui/LabelIcon.svelte';

  let { src, size, eager = false }: { src?: string; size?: number; eager?: boolean } = $props();
  let failed = $state(false);
  $effect(() => {
    void src;
    failed = false;
  });
</script>

<span class="thumb" style:width={size ? `${size}px` : undefined}>
  {#if src && !failed}
    <img {src} alt="" width="320" height="320" loading={eager ? 'eager' : 'lazy'} decoding="async" onerror={() => (failed = true)} />
  {:else}
    <LabelIcon size={size ? Math.round(size * 0.45) : 48} aria-hidden="true" />
  {/if}
</span>

<style>
  .thumb {
    flex: none; display: grid; place-items: center; width: 100%; aspect-ratio: 1; overflow: hidden;
    background: color-mix(in srgb, var(--primary) 14%, var(--surface)); color: var(--muted);
  }
  img { width: 100%; height: 100%; object-fit: cover; display: block; }
</style>

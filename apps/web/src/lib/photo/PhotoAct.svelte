<script lang="ts">
  // What was just done for a plant, in front of its photo.
  import type { Snippet } from 'svelte';
  import { onPhoto } from '#lib/draw/life.ts';
  import { Playing, type Done } from '#lib/draw/playing.svelte.ts';

  let { act, children }: { act?: Done | undefined; children: Snippet } = $props();
  const playing = new Playing(() => act);
  // Only markup made by onPhoto: no name or other input ends up in it.
  const now = $derived(playing.now && onPhoto(playing.now.kind, playing.now.ms));
</script>

<div class="moves" style:transform={now && `translateY(${-now.up / 4}%) rotate(${now.turn}deg) scaleY(${now.stretch})`}>{@render children()}</div>
{#if now}<svg class="acting" viewBox="-60 -60 420 520">{@html now.scene}</svg>{/if}

<style>
  .moves { display: flex; align-items: flex-end; justify-content: center; width: 100%; height: 100%; transform-origin: 50% 100%; }
  svg { position: absolute; left: -20%; top: -15%; width: 140%; overflow: visible; pointer-events: none; }
</style>

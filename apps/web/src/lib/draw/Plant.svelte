<script lang="ts">
  // A drawn plant. Decoration next to its name, so hidden from assistive technology.
  import { untrack } from 'svelte';
  import { Tween } from 'svelte/motion';
  import { cubicInOut } from 'svelte/easing';
  import { NEW_POT } from './life.ts';
  import { drawPlant } from './plant.ts';
  import { Playing, type Done } from './playing.svelte.ts';
  import { swingsAlong } from './scroll.ts';
  import type { PlantLook } from '#lib/userdb/repo.ts';
  import { lookOptions, recipeFor } from './species.ts';

  interface Props {
    /** Scientific name; decides what is drawn. */
    species: string;
    /** What decides the pot: the species in the guide, the plant's own id in My plants. */
    seed?: string;
    /** What the owner chose for this plant: its pot, its size, another drawing. */
    look?: PlantLook | null;
    /** 0 is well watered, 1 is very thirsty. A change is animated: a watered plant perks up. */
    droop?: number;
    /** Draw only once it comes near the screen. The space is there from the start. */
    lazy?: boolean;
    /** Let it grow out of its pot when it appears. */
    grow?: boolean;
    /** What was just done for it: shown once, for every new object. Taking it away stops it. */
    act?: Done | undefined;
  }
  let { species, seed = species, look = null, droop = 0, lazy = false, grow = false, act }: Props = $props();

  const still = typeof matchMedia !== 'undefined' && matchMedia('(prefers-reduced-motion: reduce)').matches;
  const hang = Tween.of(() => droop, { duration: still ? 0 : 900, easing: cubicInOut });

  /** How thirsty the plant was when the watering can came. */
  let thirsty = $state(0);
  /** After repotting it stays in its new pot for as long as people look at it. */
  let newPot = $state(false);
  const playing = new Playing(() => act, {
    begin: (kind) => {
      thirsty = untrack(() => hang.current);
      if (!kind) newPot = false;
    },
    end: (kind) => {
      if (kind === 'repotted') newPot = true;
    }
  });

  let near = $state(false);
  function watch(node: Element): (() => void) | undefined {
    if (!lazy) return;
    const observer = new IntersectionObserver(([entry]) => {
      if (!entry?.isIntersecting) return;
      near = true;
      observer.disconnect();
    }, { rootMargin: '600px 0px' });
    observer.observe(node);
    return () => observer.disconnect();
  }
  // Only markup made by drawPlant: no name or other input ends up in it.
  const markup = $derived.by(() => {
    if (lazy && !near) return '';
    const options = lookOptions(seed, look);
    if (newPot) options.potScale = (options.potScale ?? 1) * NEW_POT;
    return drawPlant(recipeFor(look?.drawing ?? species), { ...options, droop: playing.now?.kind === 'watered' ? thirsty : hang.current, act: playing.now });
  });
</script>

<svg viewBox="0 0 300 400" class={{ grow, acting: playing.now }} aria-hidden="true" {@attach watch} {@attach swingsAlong}>{@html markup}</svg>

<style>
  svg { display: block; width: 100%; height: auto; aspect-ratio: 3 / 4; overflow: visible; }
  .grow :global(.growth) { transform-origin: 150px 306px; animation: grow 520ms cubic-bezier(0.2, 1.1, 0.4, 1) backwards; }
  @keyframes grow { from { transform: scale(0.72, 0.3); } }
</style>

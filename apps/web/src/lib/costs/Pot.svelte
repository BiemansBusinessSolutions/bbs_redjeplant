<script lang="ts">
  // A drawn plant with the sign of a cost on its pot. Part of a larger drawing: it stands with its pot on (x, y).
  import type { DrawOptions } from '#lib/draw/plant.ts';
  import { drawPlant } from '#lib/draw/plant.ts';
  import { recipeFor } from '#lib/draw/species.ts';
  import { PLANT_SCALE, type Symbol } from './story.ts';

  interface Props { species: string; x: number; y: number; look: Omit<DrawOptions, 'droop'>; droop?: number; symbol?: Symbol; ink?: string }
  let { species, x, y, look, droop = 0, symbol, ink = '#2A1240' }: Props = $props();

  // Around the middle of a square pot, in the units of the plant drawing.
  const SIGNS: Record<Symbol, string> = {
    // A public building with columns.
    vat: 'M0 -28L30 -12V-7H-30V-12zM-24 -3H-15V15H-24zM-4.5 -3H4.5V15H-4.5zM15 -3H24V15H15zM-30 19H30V26H-30z',
    // A shop with an awning.
    store: 'M-24 -22H24L30 -6a7.5 7.5 0 0 1 -15 0a7.5 7.5 0 0 1 -15 0a7.5 7.5 0 0 1 -15 0a7.5 7.5 0 0 1 -15 0zM-23 7V25H3V10H17V25H23V7z',
    // A bank card.
    provider: 'M-24 -20H24a6 6 0 0 1 6 6V-9H-30V-14a6 6 0 0 1 6 -6zM-30 0H30V14a6 6 0 0 1 -6 6H-24a-6 6 0 0 1 -6 -6zM-20 7V13H-4V7z',
    // Two machines on top of each other.
    hosting: 'M-24 -24H24a5 5 0 0 1 5 5V-7a5 5 0 0 1 -5 5H-24a-5 5 0 0 1 -5 -5V-19a5 5 0 0 1 5 -5zM-20 -16V-10H-10V-16zM-24 3H24a5 5 0 0 1 5 5V20a5 5 0 0 1 -5 5H-24a-5 5 0 0 1 -5 -5V8a5 5 0 0 1 5 -5zM-20 11V17H-10V11z',
    // A speech bubble with a spark in it.
    ai: 'M-22 -26H22a8 8 0 0 1 8 8V8a8 8 0 0 1 -8 8H-4L-17 28V16H-22a-8 8 0 0 1 -8 -8V-18a8 8 0 0 1 8 -8zM0 -20Q2 -7 15 -5Q2 -3 0 10Q-2 -3 -15 -5Q-2 -7 0 -20z',
    // An open book.
    books: 'M-3 -17Q-16 -25 -32 -20V18Q-16 13 -3 22zM3 -17Q16 -25 32 -20V18Q16 13 3 22zM10 -9V-4Q17 -9 26 -9V-14Q17 -14 10 -9zM10 3V8Q17 3 26 3V-2Q17 -2 10 3z'
  };
  // Only markup made by drawPlant: no name or other input ends up in it.
  const markup = $derived(drawPlant(recipeFor(species), { ...look, droop, face: !symbol }));
</script>

<g transform="translate({x - 150 * PLANT_SCALE} {y - 396 * PLANT_SCALE})scale({PLANT_SCALE})">
  {@html markup}
  {#if symbol}<path d={SIGNS[symbol]} transform="translate(150 351)" fill={ink} fill-rule="evenodd" />{/if}
</g>

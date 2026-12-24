<script lang="ts">
  // A plant of someone's own, the way they chose: cut out of its photo, its photo in a frame, or its drawing.
  import Plant from '#lib/draw/Plant.svelte';
  import type { Done } from '#lib/draw/playing.svelte.ts';
  import CutoutPlant from '#lib/photo/CutoutPlant.svelte';
  import Framed from '#lib/photo/Framed.svelte';
  import type { Picture, PlantLook } from '#lib/userdb/repo.ts';

  interface Props {
    id: string;
    species: string;
    look: PlantLook;
    photoId: string | null;
    /** The photo itself, where the page already has it. */
    picture?: Picture;
    droop?: number;
    /** What was just done for it: shown once, for every new object. */
    act?: Done | undefined;
  }
  let { id, species, look, photoId, picture, droop = 0, act }: Props = $props();
</script>

{#if look.shownAs === 'cutout' && photoId}
  <CutoutPlant id={photoId} {picture} {act} />
{:else if look.shownAs === 'framed' && photoId}
  <Framed id={photoId} {act} />
{:else}
  <Plant {species} seed={id} {look} {droop} {act} />
{/if}

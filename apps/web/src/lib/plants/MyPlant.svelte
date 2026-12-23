<script lang="ts">
  // A plant of someone's own, the way they chose: its photo in a frame, or its drawing.
  import Plant from '#lib/draw/Plant.svelte';
  import Framed from '#lib/photo/Framed.svelte';
  import type { PlantLook } from '#lib/userdb/repo.ts';

  interface Props {
    id: string;
    species: string;
    look: PlantLook;
    photoId: string | null;
    droop?: number;
  }
  let { id, species, look, photoId, droop = 0 }: Props = $props();
</script>

{#if look.shownAs === 'framed' && photoId}
  <Framed id={photoId} />
{:else}
  <Plant {species} seed={id} {look} {droop} />
{/if}

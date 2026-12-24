<script lang="ts">
  // The plant in someone's own photo, without its background, as large as a drawing. Without a cut-out it is the photo in its frame.
  import { drawPlantOnly, open } from '#lib/cutout/draw.ts';
  import type { Done } from '#lib/draw/playing.svelte.ts';
  import { userDb } from '#lib/userdb/index.svelte.ts';
  import type { Picture } from '#lib/userdb/repo.ts';
  import Framed from './Framed.svelte';
  import PhotoAct from './PhotoAct.svelte';

  /** `picture` saves reading it again, and shows a change at once. */
  let { id, picture, act }: { id: string; picture?: Picture; act?: Done | undefined } = $props();
  let canvas = $state<HTMLCanvasElement>();
  let none = $state(false);

  $effect(() => {
    const target = canvas;
    if (!target) return;
    const wanted = picture;
    let gone = false;
    void (async () => {
      const found = wanted ?? (await userDb.call('getPhoto', id));
      if (gone) return;
      if (!found?.cutout) {
        none = true;
        return;
      }
      const photo = await open(found);
      if (!gone) drawPlantOnly(target, photo, found.cutout);
      photo.close();
    })().catch(() => {
      if (!gone) none = true;
    });
    return () => (gone = true);
  });
</script>

{#if none}<Framed {id} {act} />{:else}<div class="plant-photo" aria-hidden="true"><PhotoAct {act}><canvas bind:this={canvas} width="1" height="1"></canvas></PhotoAct></div>{/if}

<style>
  div { position: relative; width: 100%; aspect-ratio: 3 / 4; }
  canvas { display: block; width: 100%; height: 100%; object-fit: contain; object-position: bottom; }
</style>

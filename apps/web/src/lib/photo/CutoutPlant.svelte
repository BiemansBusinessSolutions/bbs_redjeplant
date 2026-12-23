<script lang="ts">
  // The plant in someone's own photo, without its background, as large as a drawing. Without a cut-out it is the photo in its frame.
  import { drawPlantOnly, open } from '#lib/cutout/draw.ts';
  import { userDb } from '#lib/userdb/index.svelte.ts';
  import type { Picture } from '#lib/userdb/repo.ts';
  import Framed from './Framed.svelte';

  /** `picture` saves reading it again, and shows a change at once. */
  let { id, picture }: { id: string; picture?: Picture } = $props();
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

{#if none}<Framed {id} />{:else}<div class="plant-photo" aria-hidden="true"><canvas bind:this={canvas} width="1" height="1"></canvas></div>{/if}

<style>
  div { display: flex; align-items: flex-end; justify-content: center; width: 100%; aspect-ratio: 3 / 4; }
  canvas { display: block; width: 100%; height: 100%; object-fit: contain; object-position: bottom; }
</style>

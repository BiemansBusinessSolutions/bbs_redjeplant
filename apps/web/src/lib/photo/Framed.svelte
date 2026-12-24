<script lang="ts">
  // The photo of someone's own plant in a frame, as large as a drawing. Decoration next to its name, like the drawing.
  import type { Done } from '#lib/draw/playing.svelte.ts';
  import { userDb } from '#lib/userdb/index.svelte.ts';
  import PhotoAct from './PhotoAct.svelte';

  let { id, act }: { id: string; act?: Done | undefined } = $props();
  let src = $state<string | undefined>(undefined);

  $effect(() => {
    let url: string | undefined;
    let gone = false;
    userDb.call('getPhoto', id).then(
      (photo) => {
        if (gone || !photo) return;
        src = url = URL.createObjectURL(new Blob([photo.jpeg as Uint8Array<ArrayBuffer>], { type: 'image/jpeg' }));
      },
      () => {}
    );
    return () => {
      gone = true;
      if (url) URL.revokeObjectURL(url);
    };
  });
</script>

<div class="plant-photo" aria-hidden="true"><PhotoAct {act}><div class="frame">{#if src}<img {src} alt="" />{/if}</div></PhotoAct></div>

<style>
  .plant-photo { position: relative; width: 100%; aspect-ratio: 3 / 4; }
  /* An arched window that stands on the shelf. */
  .frame {
    box-sizing: border-box; width: 84%; aspect-ratio: 3 / 4; overflow: hidden; border: clamp(4px, 0.4em, 8px) solid var(--accent);
    border-radius: 50% 50% 4% 4% / 37.5% 37.5% 3% 3%; background: var(--floor);
  }
  img { display: block; width: 100%; height: 100%; object-fit: cover; }
</style>

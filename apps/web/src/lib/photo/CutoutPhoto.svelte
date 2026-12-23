<script lang="ts">
  // The whole photo with what is cut out in colour. A tap says where something is missing, or where there is too much.
  import { drawFaded, open } from '#lib/cutout/draw.ts';
  import type { Picture } from '#lib/userdb/repo.ts';

  interface Props {
    picture: Picture;
    label: string;
    busy: boolean;
    /** The place, as fractions of the photo's width and height. */
    ontap: (x: number, y: number) => void;
  }
  let { picture, label, busy, ontap }: Props = $props();
  let canvas = $state<HTMLCanvasElement>();

  $effect(() => {
    const { cutout } = picture;
    const target = canvas;
    if (!target || !cutout) return;
    let gone = false;
    open(picture).then(
      (photo) => {
        if (!gone) drawFaded(target, photo, cutout);
        photo.close();
      },
      () => {}
    );
    return () => (gone = true);
  });

  function tap(event: MouseEvent & { currentTarget: HTMLElement }): void {
    // A key press has no place in the photo.
    if (busy || event.detail === 0) return;
    const { left, top, width, height } = event.currentTarget.getBoundingClientRect();
    ontap((event.clientX - left) / width, (event.clientY - top) / height);
  }
</script>

<button type="button" aria-label={label} aria-busy={busy} onclick={tap} style:aspect-ratio="{picture.width} / {picture.height}"><canvas bind:this={canvas}></canvas></button>

<style>
  button { display: block; width: 100%; max-width: 420px; padding: 0; overflow: hidden; border: 0; border-radius: var(--rjp-radius-md); background: var(--floor); cursor: crosshair; }
  button[aria-busy='true'] { cursor: progress; }
  canvas { display: block; width: 100%; height: 100%; }
</style>

// Draws a photo without its background.
import type { Picture } from '#lib/userdb/repo.ts';
import { SIDE, visible } from './mask.ts';

export const open = (picture: Picture): Promise<ImageBitmap> =>
  createImageBitmap(new Blob([picture.jpeg as Uint8Array<ArrayBuffer>], { type: 'image/jpeg' }));

const canvasOf = (width: number, height: number) => Object.assign(document.createElement('canvas'), { width, height });

/** The photo with only the plant in it, as large as the photo. */
function plantOnly(photo: ImageBitmap, alpha: Uint8ClampedArray): HTMLCanvasElement {
  const mask = canvasOf(SIDE, SIDE);
  const pixels = new ImageData(SIDE, SIDE);
  alpha.forEach((value, i) => (pixels.data[i * 4 + 3] = value));
  mask.getContext('2d')!.putImageData(pixels, 0, 0);
  const canvas = canvasOf(photo.width, photo.height);
  const context = canvas.getContext('2d')!;
  context.imageSmoothingQuality = 'high';
  context.drawImage(mask, 0, 0, photo.width, photo.height);
  context.globalCompositeOperation = 'source-in';
  context.drawImage(photo, 0, 0);
  return canvas;
}

/** Only the plant, and only as large as it is. */
export function drawPlantOnly(canvas: HTMLCanvasElement, photo: ImageBitmap, cutout: Uint8Array): void {
  const { alpha, box } = visible(cutout);
  const [x, y] = [box.left * photo.width, box.top * photo.height];
  const [width, height] = [(box.right - box.left) * photo.width, (box.bottom - box.top) * photo.height];
  Object.assign(canvas, { width: Math.max(1, Math.round(width)), height: Math.max(1, Math.round(height)) });
  canvas.getContext('2d')!.drawImage(plantOnly(photo, alpha), x, y, width, height, 0, 0, canvas.width, canvas.height);
}

/** The whole photo, with what is not in the cut-out faded. */
export function drawFaded(canvas: HTMLCanvasElement, photo: ImageBitmap, cutout: Uint8Array): void {
  Object.assign(canvas, { width: photo.width, height: photo.height });
  const context = canvas.getContext('2d')!;
  context.globalAlpha = 0.3;
  context.drawImage(photo, 0, 0);
  context.globalAlpha = 1;
  context.drawImage(plantOnly(photo, visible(cutout).alpha), 0, 0);
}

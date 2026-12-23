// Makes a photo small enough to keep. Drawing it again also leaves out the camera's metadata, such as the place.
import type { Picture } from '#lib/userdb/repo.ts';

/** The long side of a stored photo, in pixels (shared/user-db/README.md, Photos). */
export const LONG_SIDE = 1024;

/** The size that fits: the same proportions, never larger than it was. */
export function fit(width: number, height: number, longSide = LONG_SIDE): { width: number; height: number } {
  const scale = Math.min(1, longSide / Math.max(width, height));
  return { width: Math.max(1, Math.round(width * scale)), height: Math.max(1, Math.round(height * scale)) };
}

/** Throws when the browser cannot open the file as a picture. */
export async function shrink(file: Blob): Promise<Picture> {
  // Upright, as the camera held it.
  const bitmap = await createImageBitmap(file, { imageOrientation: 'from-image' });
  try {
    const size = fit(bitmap.width, bitmap.height);
    const canvas = document.createElement('canvas');
    Object.assign(canvas, size);
    const context = canvas.getContext('2d')!;
    // A JPEG has no transparency; without this it would turn black.
    context.fillStyle = '#fff';
    context.fillRect(0, 0, size.width, size.height);
    context.imageSmoothingQuality = 'high';
    context.drawImage(bitmap, 0, 0, size.width, size.height);
    const blob = await new Promise<Blob | null>((done) => canvas.toBlob(done, 'image/jpeg', 0.82));
    if (!blob) throw new Error('No picture');
    return { jpeg: new Uint8Array(await blob.arrayBuffer()), ...size };
  } finally {
    bitmap.close();
  }
}

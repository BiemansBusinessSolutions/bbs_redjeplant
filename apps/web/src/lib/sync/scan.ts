// Reads a QR code from a photo. A site on the home screen of an iPhone has its own storage, so what the camera app opens
// in Safari does not reach it; a photo taken from the page does.

/** The text in the QR code, or undefined when there is none to be found. */
export async function readQr(photo: Blob): Promise<string | undefined> {
  const [{ default: jsQR }, bitmap] = await Promise.all([import('jsqr'), createImageBitmap(photo)]);
  const canvas = document.createElement('canvas');
  const context = canvas.getContext('2d', { willReadFrequently: true })!;
  try {
    // A small one is quicker and hides noise; a code far away needs a larger one.
    for (const side of [600, 1200, 2000]) {
      const scale = Math.min(1, side / Math.max(bitmap.width, bitmap.height));
      canvas.width = Math.round(bitmap.width * scale);
      canvas.height = Math.round(bitmap.height * scale);
      context.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
      const { data } = context.getImageData(0, 0, canvas.width, canvas.height);
      const found = jsQR(data, canvas.width, canvas.height, { inversionAttempts: 'dontInvert' });
      if (found?.data) return found.data;
      if (scale === 1) break;
    }
    return undefined;
  } finally {
    bitmap.close();
  }
}

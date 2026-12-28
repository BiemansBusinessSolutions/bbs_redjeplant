// Reads a QR code: live from the camera, or from a photo. A site on the home screen of an iPhone has its own storage, so what the
// camera app opens in Safari does not reach it; what the page itself sees does.

type Source = HTMLVideoElement | ImageBitmap;
type Area = readonly [x: number, y: number, width: number, height: number];

/** Looks for a QR code in an area of the picture, made no larger than `side`. */
async function reader(): Promise<(source: Source, area: Area, side: number) => string | undefined> {
  const { default: jsQR } = await import('jsqr');
  const canvas = document.createElement('canvas');
  const context = canvas.getContext('2d', { willReadFrequently: true })!;
  return (source, area, side) => {
    const scale = Math.min(1, side / Math.max(area[2], area[3]));
    canvas.width = Math.round(area[2] * scale);
    canvas.height = Math.round(area[3] * scale);
    context.drawImage(source, ...area, 0, 0, canvas.width, canvas.height);
    const { data } = context.getImageData(0, 0, canvas.width, canvas.height);
    return jsQR(data, canvas.width, canvas.height, { inversionAttempts: 'dontInvert' })?.data || undefined;
  };
}

/** The text in the QR code on a photo, or undefined when there is none to be found. */
export async function readQr(photo: Blob): Promise<string | undefined> {
  const [read, bitmap] = await Promise.all([reader(), createImageBitmap(photo)]);
  try {
    // A small one is quicker and hides noise; a code far away needs a larger one.
    for (const side of [600, 1200, 2000]) {
      const text = read(bitmap, [0, 0, bitmap.width, bitmap.height], side);
      if (text !== undefined) return text;
      if (side >= Math.max(bitmap.width, bitmap.height)) break;
    }
    return undefined;
  } finally {
    bitmap.close();
  }
}

/** Whether there is something to scan with: a camera, or a phone or tablet, which can at least take a photo. */
export async function canScan(): Promise<boolean> {
  if (matchMedia('(pointer: coarse)').matches) return true;
  const devices = await navigator.mediaDevices?.enumerateDevices().catch(() => []);
  return devices?.some((d) => d.kind === 'videoinput') ?? false;
}

/**
 * Shows the camera in `video` and looks for QR codes in the square in the middle, until `signal` stops it. `onfound` gets each
 * text that it sees. Rejects when there is no camera, or when it may not be used.
 */
export async function watch(video: HTMLVideoElement, onfound: (text: string) => void, signal: AbortSignal): Promise<void> {
  if (!navigator.mediaDevices) throw new DOMException('no camera', 'NotFoundError');
  const stream = await navigator.mediaDevices.getUserMedia({ audio: false, video: { facingMode: { ideal: 'environment' }, width: { ideal: 1280 }, height: { ideal: 720 } } });
  const stop = () => {
    for (const track of stream.getTracks()) track.stop();
    video.srcObject = null;
  };
  if (signal.aborted) return stop();
  signal.addEventListener('abort', stop, { once: true });
  video.srcObject = stream;
  const [read] = await Promise.all([reader(), video.play()]);
  while (!signal.aborted) {
    const side = Math.min(video.videoWidth, video.videoHeight);
    const text = side ? read(video, [(video.videoWidth - side) / 2, (video.videoHeight - side) / 2, side, side], 720) : undefined;
    if (text !== undefined) onfound(text);
    await new Promise((done) => setTimeout(done, 120));
  }
}

// Finds the plant in a photo, on the device (shared/cutout/README.md). In a worker, because it takes a few seconds.
import { env, InferenceSession, Tensor } from 'onnxruntime-web/wasm';
import config from '../../../../../shared/cutout/model.json';
import decoderUrl from '../../../../../shared/cutout/decoder.onnx?url';
import encoderUrl from '../../../../../shared/cutout/encoder.onnx?url';
import { best, part, tapped, type Mask } from './mask.ts';

export type CutRequest = { id: number; jpeg: Uint8Array } | { id: number; cutout: Uint8Array; x: number; y: number };
export type CutResponse = { id: number; cutout: Uint8Array | undefined } | { id: number; error: string };

// More threads need headers that the site does not send.
env.wasm.numThreads = 1;
const { side, prompts } = config;

async function load(url: string): Promise<InferenceSession> {
  const response = await fetch(url);
  if (!response.ok) throw new Error(`cut-out model: HTTP ${response.status}`);
  return InferenceSession.create(new Uint8Array(await response.arrayBuffer()));
}

let decoder: Promise<InferenceSession> | undefined;
/** What the model remembers of the photo, so that every tap on it is quick. */
let seen: { embedding: Tensor; width: number; height: number } | undefined;

async function look(jpeg: Uint8Array): Promise<void> {
  seen = undefined;
  const bitmap = await createImageBitmap(new Blob([jpeg as Uint8Array<ArrayBuffer>], { type: 'image/jpeg' }));
  const scale = side / Math.max(bitmap.width, bitmap.height);
  const [width, height] = [bitmap.width, bitmap.height].map((length) => Math.max(1, Math.round(length * scale))) as [number, number];
  const context = new OffscreenCanvas(width, height).getContext('2d')!;
  context.drawImage(bitmap, 0, 0, width, height);
  bitmap.close();
  const { data } = context.getImageData(0, 0, width, height);
  const pixels = new Float32Array(width * height * 3);
  for (let from = 0, to = 0; from < data.length; from += 4) {
    pixels[to++] = data[from]!;
    pixels[to++] = data[from + 1]!;
    pixels[to++] = data[from + 2]!;
  }
  const encoder = await load(encoderUrl);
  try {
    const { image_embeddings } = await encoder.run({ input_image: new Tensor('float32', pixels, [height, width, 3]) });
    seen = { embedding: image_embeddings as Tensor, width, height };
  } finally {
    await encoder.release();
  }
}

async function masks(prompt: number[][]): Promise<Mask[]> {
  if (!seen) throw new Error('No photo');
  const { embedding, width, height } = seen;
  decoder ??= load(decoderUrl);
  decoder.catch(() => (decoder = undefined));
  // The model wants an empty point when there is no box.
  const points = prompt.some((point) => point[2] === 2) ? prompt : [...prompt, [0, 0, -1]];
  const { iou_predictions, low_res_masks } = await (await decoder).run({
    image_embeddings: embedding,
    point_coords: new Tensor('float32', points.flatMap(([x, y]) => [x! * width, y! * height]), [1, points.length, 2]),
    point_labels: new Tensor('float32', points.map((point) => point[2]!), [1, points.length]),
    mask_input: new Tensor('float32', new Float32Array(256 * 256), [1, 1, 256, 256]),
    has_mask_input: new Tensor('float32', new Float32Array(1), [1])
  });
  const all = low_res_masks!.data as Float32Array;
  const [w, h] = [width, height].map((length) => Math.max(1, Math.round((length * 256) / side))) as [number, number];
  return Array.from(iou_predictions!.data as Float32Array, (iou, n) => {
    const logits = new Float32Array(w * h);
    for (let y = 0; y < h; y++) logits.set(all.subarray((n * 256 + y) * 256, (n * 256 + y) * 256 + w), y * w);
    return { width: w, height: h, logits, iou };
  });
}

async function answer(request: CutRequest): Promise<Uint8Array | undefined> {
  if ('jpeg' in request) {
    await look(request.jpeg);
    const all: Mask[] = [];
    for (const prompt of prompts) all.push(...(await masks(prompt)));
    return best(all);
  }
  const { cutout, x, y } = request;
  const area = part(await masks([[x, y, 1]]), x, y);
  return area && tapped(cutout, area, x, y);
}

const post = (message: CutResponse) => (self as unknown as Worker).postMessage(message);
self.onmessage = ({ data }: MessageEvent<CutRequest>) =>
  void answer(data).then(
    (cutout) => post({ id: data.id, cutout }),
    (e: unknown) => post({ id: data.id, error: e instanceof Error ? e.message : String(e) })
  );

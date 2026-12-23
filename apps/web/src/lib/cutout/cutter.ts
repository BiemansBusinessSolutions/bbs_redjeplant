// The page's side of the worker that cuts plants out. It starts, and downloads the model, only when someone asks for it.
import type { CutRequest, CutResponse } from './worker.ts';

export class Cutter {
  #worker: Worker | undefined;
  #photo: Uint8Array | undefined;
  #pending = new Map<number, { resolve: (cutout: Uint8Array | undefined) => void; reject: (e: Error) => void }>();
  #nextId = 1;

  /** The plant in the photo; undefined when none is found. */
  async cut(jpeg: Uint8Array): Promise<Uint8Array | undefined> {
    const cutout = await this.#ask({ jpeg });
    this.#photo = jpeg;
    return cutout;
  }

  /** The cut-out after a tap, at fractions of the photo's sides; undefined when there is nothing to add or take away. */
  async tap(jpeg: Uint8Array, cutout: Uint8Array, x: number, y: number): Promise<Uint8Array | undefined> {
    // After a reload the worker has not seen the photo yet.
    if (this.#photo !== jpeg) await this.cut(jpeg);
    return this.#ask({ cutout, x, y });
  }

  close(error = new Error('Closed')): void {
    this.#worker?.terminate();
    this.#worker = this.#photo = undefined;
    for (const { reject } of this.#pending.values()) reject(error);
    this.#pending.clear();
  }

  #ask(request: { jpeg: Uint8Array } | { cutout: Uint8Array; x: number; y: number }): Promise<Uint8Array | undefined> {
    const worker = (this.#worker ??= this.#start());
    const id = this.#nextId++;
    return new Promise((resolve, reject) => {
      this.#pending.set(id, { resolve, reject });
      worker.postMessage({ id, ...request } satisfies CutRequest);
    });
  }

  #start(): Worker {
    const worker = new Worker(new URL('./worker.ts', import.meta.url), { type: 'module' });
    worker.onmessage = ({ data }: MessageEvent<CutResponse>) => {
      const pending = this.#pending.get(data.id);
      this.#pending.delete(data.id);
      if ('error' in data) pending?.reject(new Error(data.error));
      else pending?.resolve(data.cutout);
    };
    worker.onerror = (e) => this.close(new Error(e.message || 'Cut-out worker failed'));
    return worker;
  }
}

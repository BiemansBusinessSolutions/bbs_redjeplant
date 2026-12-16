// UUIDv7 record ids (shared/ids/SPEC.md) and the hybrid logical clock used as each record's `hlc`.

const hex = (bytes: Uint8Array) => Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');

const cryptoRandom = (n: number) => crypto.getRandomValues(new Uint8Array(n));

/** A lowercase UUIDv7: 48-bit unix ms, version 7, variant 10, 74 random bits. */
export function uuidv7(now: number = Date.now(), random: (n: number) => Uint8Array = cryptoRandom): string {
  const b = new Uint8Array(16);
  b.set(random(10), 6);
  let ms = now;
  for (let i = 5; i >= 0; i--) {
    b[i] = ms % 256;
    ms = Math.floor(ms / 256);
  }
  b[6] = (b[6]! & 0x0f) | 0x70;
  b[8] = (b[8]! & 0x3f) | 0x80;
  const h = hex(b);
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}`;
}

/** `<unix_ms 13 digits>-<counter 4 hex>-<device id>`; strictly increasing per device, also across reloads. */
export class HlcClock {
  #ms = 0;
  #counter = -1;
  readonly #deviceId: string;
  readonly #now: () => number;

  constructor(deviceId: string, last?: string, now: () => number = Date.now) {
    this.#deviceId = deviceId;
    this.#now = now;
    if (last) {
      const [ms, counter] = last.split('-');
      this.#ms = Number(ms);
      this.#counter = parseInt(counter ?? '0', 16);
    }
  }

  /** Moves the clock up to `hlc` (e.g. after an import), so the next tick sorts above it. */
  observe(hlc: string): void {
    const [ms, counter] = hlc.split('-');
    const m = Number(ms);
    const c = parseInt(counter ?? '0', 16);
    if (m > this.#ms || (m === this.#ms && c > this.#counter)) {
      this.#ms = m;
      this.#counter = c;
    }
  }

  tick(): string {
    const now = this.#now();
    if (now > this.#ms) {
      this.#ms = now;
      this.#counter = 0;
    } else if (this.#counter >= 0xffff) {
      this.#ms += 1;
      this.#counter = 0;
    } else {
      this.#counter += 1;
    }
    return `${String(this.#ms).padStart(13, '0')}-${this.#counter.toString(16).padStart(4, '0')}-${this.#deviceId}`;
  }
}

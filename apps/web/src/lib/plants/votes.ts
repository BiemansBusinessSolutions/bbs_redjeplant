// Likes and dislikes of the gallery photos. The server only gets a random number that this device makes for one photo,
// so votes for different photos cannot be put together. What was voted here stays on the device, for the buttons.
export type Vote = -1 | 0 | 1;
type Mine = Record<string, { voter: string; vote: Vote }>;
type Store = Pick<Storage, 'getItem' | 'setItem'>;

const KEY = 'rjp.votes';

export class Votes {
  readonly #store: Store;
  readonly #fetch: typeof fetch;

  constructor(store: Store, doFetch: typeof fetch = (...args) => fetch(...args)) {
    this.#store = store;
    this.#fetch = doFetch;
  }

  #mine(): Mine {
    try {
      return (JSON.parse(this.#store.getItem(KEY) ?? '{}') ?? {}) as Mine;
    } catch {
      return {};
    }
  }

  mine(photo: string): Vote {
    return this.#mine()[photo]?.vote ?? 0;
  }

  #keep(photo: string, voter: string, vote: Vote): void {
    this.#store.setItem(KEY, JSON.stringify({ ...this.#mine(), [photo]: { voter, vote } }));
  }

  /**
   * Throws when the server did not take it; the vote is then as it was. Kept before it is sent: whoever leaves the page
   * or presses again before the answer must still have the number, or the vote cannot be taken back.
   */
  async vote(photo: string, vote: Vote): Promise<void> {
    const before = this.mine(photo);
    const voter = this.#mine()[photo]?.voter
      ?? Array.from(crypto.getRandomValues(new Uint8Array(16)), (b) => b.toString(16).padStart(2, '0')).join('');
    this.#keep(photo, voter, vote);
    try {
      const response = await this.#fetch(`/v1/gallery/votes/${photo}`, {
        method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ voter, vote }), keepalive: true
      });
      if (!response.ok) throw new Error(`vote: HTTP ${response.status}`);
    } catch (error) {
      // A page that is being left ends here too, although the server has the vote. It runs no more timers, so it stops here.
      await new Promise((resolve) => setTimeout(resolve));
      this.#keep(photo, voter, before);
      throw error;
    }
  }

  /** The score per photo of a plant. Empty when the server cannot be reached: the photos then keep their own order. */
  async scores(species: string): Promise<Record<string, number>> {
    try {
      const response = await this.#fetch(`/v1/gallery/scores/${species}`, { cache: 'no-store', signal: AbortSignal.timeout(2000) });
      return response.ok ? ((await response.json()) as { scores: Record<string, number> }).scores : {};
    } catch {
      return {};
    }
  }
}

/** Best score first; photos with the same score keep their order. */
export function byScore<T extends { id: string }>(photos: readonly T[], scores: Record<string, number>): T[] {
  return photos.toSorted((a, b) => (scores[b.id] ?? 0) - (scores[a.id] ?? 0));
}

/** Puts each photo in the shortest column, so that the first photos stay at the top. */
export function intoColumns<T extends { width: number; height: number }>(photos: readonly T[], count: number): T[][] {
  const columns = Array.from({ length: count }, () => ({ height: 0, photos: [] as T[] }));
  for (const photo of photos) {
    const shortest = columns.reduce((a, b) => (b.height < a.height ? b : a));
    shortest.photos.push(photo);
    shortest.height += photo.height / photo.width + 0.2; // 0.2: the line below a photo
  }
  return columns.map((c) => c.photos);
}

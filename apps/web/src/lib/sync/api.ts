// The requests of sync (shared/sync/SPEC.md §4).
export type SubscriptionState = 'active' | 'lapsed' | 'none';

export interface Subscription {
  state: SubscriptionState;
  provider: 'stripe' | 'google' | 'apple' | 'gift' | null;
  /** Sync works until this moment (UTC). */
  until: string | null;
  renews: boolean;
  /** When what is on the server will be deleted, after a subscription ended. */
  kept_until: string | null;
}

export interface GardenInfo {
  epoch: string;
  billing_ref: string;
  seq: number;
  records: number;
  photo_bytes: number;
  photo_bytes_max: number;
  subscription: Subscription;
  devices: { id: string; data: string }[];
}

export interface PullPage {
  epoch: string;
  next: number;
  more: boolean;
  records: { id: string; version: number; data: string }[];
}

export interface PushResult {
  epoch: string;
  results: { id: string; ok: boolean; version: number }[];
}

/** An answer other than 200, with the code of the server, or `offline` when there was no answer. */
export class SyncError extends Error {
  override name = 'SyncError';
  readonly code: string;
  constructor(code: string) {
    super(code);
    this.code = code;
  }
}

export class SyncApi {
  readonly #token: string | undefined;
  readonly #fetch: typeof fetch;
  readonly #base: string;

  /** Without a token only `pairing` works. */
  constructor(token: string | undefined, doFetch: typeof fetch = (...args) => fetch(...args), base = '') {
    this.#token = token;
    this.#fetch = doFetch;
    this.#base = base;
  }

  async #send(method: string, path: string, body?: BodyInit, type?: string): Promise<Response> {
    let response: Response;
    try {
      response = await this.#fetch(`${this.#base}/v1/${path}`, {
        method,
        headers: { ...(this.#token ? { Authorization: `Bearer ${this.#token}` } : {}), ...(type ? { 'Content-Type': type } : {}) },
        ...(body === undefined ? {} : { body }),
        cache: 'no-store',
        credentials: 'omit',
        signal: AbortSignal.timeout(60_000)
      });
    } catch {
      throw new SyncError('offline');
    }
    if (response.ok) return response;
    const answer = (await response.json().catch(() => null)) as { error?: unknown } | null;
    throw new SyncError(typeof answer?.error === 'string' ? answer.error : 'server_error');
  }

  /** A request in JSON as this garden, for example `json('GET', 'sync/garden')`. The payment pages use it too. */
  async json<T>(method: string, path: string, body?: unknown): Promise<T> {
    const response = await (body === undefined ? this.#send(method, path) : this.#send(method, path, JSON.stringify(body), 'application/json'));
    try {
      return (await response.json()) as T;
    } catch {
      // The offline page of a hotel's Wi-Fi, for example.
      throw new SyncError('offline');
    }
  }

  garden = (): Promise<GardenInfo> => this.json('GET', 'sync/garden');
  create = (): Promise<GardenInfo> => this.json('PUT', 'sync/garden');
  delete = (): Promise<unknown> => this.json('DELETE', 'sync/garden');
  takeOver = (from: string): Promise<GardenInfo> => this.json('POST', 'sync/garden/take-over', { from });
  pull = (epoch: string, since: number): Promise<PullPage> => this.json('GET', `sync/records?epoch=${encodeURIComponent(epoch)}&since=${since}`);
  push = (epoch: string, records: { id: string; base: number; data: string }[]): Promise<PushResult> => this.json('POST', 'sync/records', { epoch, records });
  describeDevice = (data: string): Promise<unknown> => this.json('PUT', 'sync/device', { data });
  removeDevice = (id: string): Promise<unknown> => this.json('DELETE', `sync/devices/${id}`);
  pairing = (id: string): Promise<{ data: string | null }> => this.json('GET', `sync/pair/${id}`);
  answerPairing = (id: string, data: string): Promise<unknown> => this.json('PUT', `sync/pair/${id}`, { data });

  async storePhoto(name: string, data: Uint8Array): Promise<void> {
    await this.#send('PUT', `sync/photos/${name}`, data as Uint8Array<ArrayBuffer>, 'application/octet-stream');
  }

  async deletePhoto(name: string): Promise<void> {
    await this.#send('DELETE', `sync/photos/${name}`);
  }

  async photo(name: string): Promise<Uint8Array> {
    const response = await this.#send('GET', `sync/photos/${name}`);
    try {
      return new Uint8Array(await response.arrayBuffer());
    } catch {
      throw new SyncError('offline');
    }
  }
}

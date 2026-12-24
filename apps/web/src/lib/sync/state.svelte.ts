// Sync on this device: whether it is on, with which code, and when a round runs (shared/sync/SPEC.md §5, §7 and §8).
// The crypto and the list of names are loaded only when they are needed; most people do not use sync.
import { fromBase64, toBase64 } from '../userdb/base64.ts';
import type { SyncSettings } from '../userdb/sync-store.ts';
import { SyncApi, SyncError, type GardenInfo, type Subscription } from './api.ts';
import type { SyncDb } from './engine.ts';

export type SyncStatus = 'loading' | 'off' | 'on';

/** Waits this long after a change, so that a few in a row go together. */
const AFTER_CHANGE = 4_000;
const EVERY = 15 * 60_000;
/** After an error, and then ever longer. */
const RETRY = 30_000;

const code = (e: unknown): string => (e instanceof SyncError ? e.code : 'unexpected');

export class SyncState {
  status = $state<SyncStatus>('loading');
  /** The code, as 14 bytes. */
  entropy = $state.raw<Uint8Array | undefined>(undefined);
  /** Whether the user said to have kept the code. Until then there is nothing to pay or to sync. */
  kept = $state(false);
  /** What the server last said. */
  garden = $state.raw<GardenInfo | undefined>(undefined);
  token = $state<string | undefined>(undefined);
  running = $state(false);
  /** Why the last round failed: a code of the server, `offline` or `unexpected`. */
  problem = $state<string | undefined>(undefined);
  last = $state<Date | undefined>(undefined);

  readonly #db: SyncDb;
  readonly #fetch: typeof fetch | undefined;
  #root: Uint8Array | undefined;
  #old: string | undefined;
  #round: Promise<void> | undefined;
  #again = false;
  #timer: ReturnType<typeof setTimeout> | undefined;
  #failures = 0;

  constructor(db: SyncDb, doFetch?: typeof fetch) {
    this.#db = db;
    this.#fetch = doFetch;
  }

  #api = (token: string): SyncApi => new SyncApi(token, this.#fetch);

  /** What the user has to do something about; an error of the network solves itself. */
  get attention(): 'gone' | 'lapsed' | 'full' | undefined {
    if (this.status !== 'on') return undefined;
    if (this.problem === 'unknown_garden') return 'gone';
    if (this.problem === 'full') return 'full';
    return this.garden?.subscription.state === 'lapsed' ? 'lapsed' : undefined;
  }

  /** Reads the settings. Call it once the user DB is open. */
  async load(): Promise<void> {
    await this.#use(await this.#db.call('syncSettings'));
  }

  /** Whether a round or a change of garden is going on. */
  get busy(): boolean {
    return this.#round !== undefined;
  }

  /** Follows what another tab changed. */
  async refresh(): Promise<void> {
    const s = await this.#db.call('syncSettings');
    const sameCode = s.sync_code === (this.entropy && toBase64(this.entropy));
    if (this.status !== 'loading' && sameCode && (s.sync_kept === '1') === this.kept && s.sync_old === this.#old) return;
    if (!sameCode) this.garden = this.problem = undefined;
    await this.#use(s);
  }

  async #use(s: SyncSettings): Promise<void> {
    if (!s.sync_code || !s.sync_root) {
      this.entropy = this.garden = this.token = this.problem = this.last = this.#root = this.#old = undefined;
      this.kept = false;
      this.status = 'off';
      return;
    }
    const { GardenKeys } = await import('./crypto.ts');
    this.#root = fromBase64(s.sync_root);
    this.token = new GardenKeys(this.#root).token;
    this.entropy = fromBase64(s.sync_code);
    this.kept = s.sync_kept === '1';
    this.#old = s.sync_old;
    this.last = s.sync_last ? new Date(s.sync_last) : undefined;
    this.status = 'on';
  }

  async #open(entropy: Uint8Array): Promise<{ settings: SyncSettings; api: SyncApi }> {
    const { deriveRoot, GardenKeys } = await import('./crypto.ts');
    const root = await deriveRoot(entropy);
    return { settings: { sync_code: toBase64(entropy), sync_root: toBase64(root) }, api: this.#api(new GardenKeys(root).token) };
  }

  /** Ends the round that runs, and keeps others from starting, while the garden changes. */
  async #alone<T>(fn: () => Promise<T>): Promise<T> {
    this.#calm();
    while (this.#round) await this.#round;
    let done!: () => void;
    this.#round = new Promise((resolve) => (done = resolve));
    try {
      await this.refresh();
      return await fn();
    } finally {
      this.#round = undefined;
      done();
      if (this.#again) this.soon(0);
    }
  }

  /** A new garden with a new code. Nothing leaves the device before there is a subscription. */
  async start(): Promise<void> {
    await this.#alone(async () => {
      if (this.status === 'on') return;
      const { newEntropy } = await import('./code.ts');
      const { settings, api } = await this.#open(newEntropy());
      const garden = await api.create();
      await this.#switch(settings);
      this.garden = garden;
    });
  }

  /** Looks whether there is a garden with this code. Throws a SyncError `unknown_garden` when there is none. */
  async find(entropy: Uint8Array): Promise<GardenInfo> {
    return (await this.#open(entropy)).api.garden();
  }

  /** Puts the plants on this device and those of a garden together. */
  async join(entropy: Uint8Array): Promise<void> {
    await this.#alone(async () => {
      const { settings, api } = await this.#open(entropy);
      const garden = await api.garden();
      await this.#switch({ ...settings, sync_kept: '1' });
      this.garden = garden;
    });
    await this.sync();
  }

  async keep(): Promise<void> {
    await this.#db.call('setSyncSettings', { sync_kept: '1' });
    this.kept = true;
    await this.sync();
  }

  /** Another code for the same plants, and the subscription goes along. Other devices need the new code after this. */
  async replace(): Promise<void> {
    await this.sync();
    if (this.problem) throw new SyncError(this.problem);
    if (this.garden?.subscription.state !== 'active') throw new SyncError('subscription_required');
    await this.#alone(async () => {
      const { newEntropy } = await import('./code.ts');
      const { settings, api } = await this.#open(newEntropy());
      await api.create();
      // From here the new code is safe on this device; every round first finishes the move.
      await this.#switch({ ...settings, sync_old: this.token });
    });
    await this.sync();
  }

  /** Only this device stops; its plants stay, and so does the garden. */
  stop(): Promise<void> {
    return this.#alone(() => this.#switch({}));
  }

  /** Deletes what is on the server, and stops. The plants stay on every device. */
  async delete(): Promise<void> {
    await this.#alone(async () => {
      if (!this.token) return;
      if (this.#old) await this.#ignoreGone(this.#api(this.#old).delete());
      await this.#ignoreGone(this.#api(this.token).delete());
      await this.#switch({});
    });
  }

  async #ignoreGone(request: Promise<unknown>): Promise<boolean> {
    try {
      await request;
      return true;
    } catch (e) {
      if (code(e) !== 'unknown_garden') throw e;
      return false;
    }
  }

  async #switch(settings: SyncSettings): Promise<void> {
    const none = { sync_code: undefined, sync_root: undefined, sync_kept: undefined, sync_old: undefined, sync_last: undefined };
    await this.#db.call('syncStartOver', { ...none, ...settings });
    this.problem = this.garden = undefined;
    await this.#use(settings);
  }

  /** The payment page knows it first. */
  paid(subscription: Subscription): void {
    if (this.garden) this.garden = { ...this.garden, subscription };
    void this.sync();
  }

  // --- When a round runs ---

  /** One round, now. When one runs already, another follows it, because that one may have missed the last change. Never throws. */
  sync(): Promise<void> {
    if (this.status !== 'on') return Promise.resolve();
    if (this.#round) {
      this.#again = true;
      return this.#round;
    }
    this.#calm();
    this.running = true;
    this.#round = this.#run().finally(() => {
      this.#round = undefined;
      this.running = false;
    });
    return this.#round;
  }

  async #run(): Promise<void> {
    try {
      do {
        this.#again = false;
        await this.refresh();
        if (!this.token) return;
        await this.#once();
      } while (this.#again);
      this.problem = undefined;
      this.#failures = 0;
      this.last = new Date();
      await this.#db.call('setSyncSettings', { sync_last: this.last.toISOString() });
    } catch (e) {
      this.#again = false;
      this.problem = code(e);
      if (this.problem === 'unexpected') console.error('sync', e);
      if (this.attention !== 'gone') this.soon(RETRY * 2 ** Math.min(this.#failures++, 5));
    }
  }

  async #once(): Promise<void> {
    const [{ syncRound }, { GardenKeys }] = await Promise.all([import('./engine.ts'), import('./crypto.ts')]);
    const api = this.#api(this.token!);
    // The garden that this one takes over from may be gone already, when the last answer got lost.
    if (this.#old && !(await this.#ignoreGone(api.takeOver(this.#old)))) await this.#forgetOld();
    this.garden = await syncRound(this.#db, api, new GardenKeys(this.#root!));
    if (this.#old && this.garden.subscription.state === 'active') {
      await this.#ignoreGone(this.#api(this.#old).delete());
      await this.#forgetOld();
    }
  }

  async #forgetOld(): Promise<void> {
    await this.#db.call('setSyncSettings', { sync_old: undefined });
    this.#old = undefined;
  }

  #calm(): void {
    clearTimeout(this.#timer);
    this.#timer = undefined;
  }

  /** A round after a while; a later call moves it. */
  soon(wait = AFTER_CHANGE): void {
    this.#calm();
    if (this.status === 'on') this.#timer = setTimeout(() => void this.sync(), wait);
  }

  /** For reminders: what other devices did, unless that takes too long. */
  fresh(limit = 8_000): Promise<void> {
    return Promise.race([this.sync(), new Promise<void>((resolve) => setTimeout(resolve, limit))]);
  }

  /** Runs a round when the app opens or comes back, and when there is a connection again. Returns how to stop. */
  watch(): () => void {
    const seen = (): void => {
      if (document.visibilityState === 'visible') void this.sync();
      // Going away with a change that still waits.
      else if (this.#timer !== undefined) void this.sync();
    };
    const online = (): void => void this.sync();
    void this.sync();
    document.addEventListener('visibilitychange', seen);
    window.addEventListener('online', online);
    const every = setInterval(() => document.visibilityState === 'visible' && void this.sync(), EVERY);
    return () => {
      document.removeEventListener('visibilitychange', seen);
      window.removeEventListener('online', online);
      clearInterval(every);
      this.#calm();
    };
  }
}

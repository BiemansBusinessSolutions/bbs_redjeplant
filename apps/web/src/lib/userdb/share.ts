// Several tabs, one database: OPFS access handles are exclusive, so the database is open in one tab at a time, and a Web Lock
// says in which. A tab closes it when another one asks for it, and when it is hidden: a phone may freeze a hidden tab at any
// moment, and a frozen tab can't answer. The next call opens it again.
import { UserDbClient } from './client.ts';

const LOCK_NAME = 'rjp-user-db';
/** Which tab had the database last. */
const LAST_KEY = 'rjp-user-db-tab';
const ASK_EVERY = 1_000;
/** After this long without an answer, the user hears that another tab has it. */
const PATIENCE = 2_000;
const LOOK_EVERY = 250;
/** A tab that just closed or froze may need a moment to let go of the files. */
const RETRIES = [100, 200, 400, 800, 1_600, 3_000];

const sleep = (ms: number): Promise<void> => new Promise((resolve) => setTimeout(resolve, ms));

export interface ShareHooks {
  /** Work of more than one call, that must not lose the database halfway. */
  busy: () => boolean;
  /** Another tab has the database and does not let go. */
  onWait: () => void;
  /** Open, and whether another tab had it since this one did. */
  onOpen: (changed: boolean) => void;
  onError: (e: unknown) => void;
}

export class SharedUserDb {
  readonly #hooks: ShareHooks;
  readonly #tab = Math.random().toString(36).slice(2);
  readonly #channel = new BroadcastChannel(LOCK_NAME);
  #client: UserDbClient | undefined;
  #opening: Promise<UserDbClient> | undefined;
  #unlock: (() => void) | undefined;
  #calls = 0;
  #asked = false;
  #timer: ReturnType<typeof setTimeout> | undefined;

  constructor(hooks: ShareHooks) {
    this.#hooks = hooks;
    this.#channel.onmessage = () => {
      if (!this.#client) return;
      this.#asked = true;
      this.#letGo();
    };
    document.addEventListener('visibilitychange', () => {
      if (document.hidden) this.#letGo();
      else this.open().catch(() => {});
    });
  }

  /** Opens the database, or waits for the tab that has it. */
  open(): Promise<UserDbClient> {
    this.#opening ??= this.#take().catch((e: unknown) => {
      this.#drop();
      this.#hooks.onError(e);
      throw e;
    });
    return this.#opening;
  }

  async run<T>(fn: (client: UserDbClient) => Promise<T>): Promise<T> {
    this.#calls++;
    try {
      return await fn(await this.open());
    } finally {
      this.#calls--;
      if (document.hidden) this.#letGo();
    }
  }

  async #take(): Promise<UserDbClient> {
    const ask = (): void => this.#channel.postMessage('ask');
    const asking = setInterval(ask, ASK_EVERY);
    const waiting = setTimeout(() => this.#hooks.onWait(), PATIENCE);
    try {
      await new Promise<void>((resolve, reject) => {
        navigator.locks
          .request(LOCK_NAME, () => new Promise<void>((unlock) => {
            this.#unlock = unlock;
            resolve();
          }))
          .catch(reject);
        ask();
      });
    } finally {
      clearInterval(asking);
      clearTimeout(waiting);
    }
    this.#client = await this.#start();
    this.#hooks.onOpen(this.#changed());
    if (document.hidden) this.#letGo();
    return this.#client;
  }

  async #start(): Promise<UserDbClient> {
    const onFail = (e: Error): void => {
      this.#drop();
      this.#hooks.onError(e);
    };
    for (const wait of RETRIES) {
      try {
        return await UserDbClient.start({ onFail });
      } catch {
        await sleep(wait);
      }
    }
    return UserDbClient.start({ onFail });
  }

  #changed(): boolean {
    try {
      const last = localStorage.getItem(LAST_KEY);
      localStorage.setItem(LAST_KEY, this.#tab);
      return last !== this.#tab;
    } catch {
      return true;
    }
  }

  #drop(): void {
    this.#client = this.#opening = undefined;
    this.#asked = false;
    this.#unlock?.();
    this.#unlock = undefined;
  }

  /** Closes the database as soon as nothing here uses it, unless that is no longer needed. */
  #letGo(): void {
    this.#timer ??= setTimeout(() => {
      this.#timer = undefined;
      if (!this.#client || !(this.#asked || document.hidden)) return;
      if (this.#calls > 0 || this.#hooks.busy()) return this.#letGo();
      void this.#close(this.#client);
    }, LOOK_EVERY);
  }

  async #close(client: UserDbClient): Promise<void> {
    const unlock = this.#unlock;
    // A call from here on waits for the lock, like that of any other tab.
    this.#client = this.#opening = this.#unlock = undefined;
    this.#asked = false;
    await client.close();
    unlock?.();
  }
}

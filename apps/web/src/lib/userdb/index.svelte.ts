// The app's user DB: one tab owns it (Web Lock); screens call the repository through the worker.
import { UserDbClient, type RepoArgs, type RepoResult } from './client.ts';
import { MERGE_METHODS, WRITE_METHODS, type RepoMethod } from './protocol.ts';

export type UserDbStatus = 'idle' | 'loading' | 'ready' | 'other-tab' | 'unsupported' | 'error';

const LOCK_NAME = 'rjp-user-db';

class UserDbState {
  status = $state<UserDbStatus>('idle');
  error = $state<string | undefined>(undefined);
  /** Bumped after every write so screens re-query. */
  revision = $state(0);
  /** Bumped after every write of the user, and not after what sync brings in. */
  ownChanges = $state(0);
  #client: UserDbClient | undefined;
  #starting: Promise<void> | undefined;

  start(): Promise<void> {
    this.#starting ??= this.#start();
    return this.#starting;
  }

  async #start(): Promise<void> {
    if (typeof navigator === 'undefined' || !navigator.locks || !navigator.storage?.getDirectory) {
      this.status = 'unsupported';
      return;
    }
    this.status = 'loading';
    // Resolves once this tab has the lock (and the DB opened or failed) or knows another tab has it.
    await new Promise<void>((decided) => {
      const hold = async (lock: Lock | null): Promise<void> => {
        if (!lock) return;
        await this.#open();
        decided();
        // Keep the lock for the life of the page.
        await new Promise(() => {});
      };
      navigator.locks
        .request(LOCK_NAME, { ifAvailable: true }, async (lock) => {
          if (lock) return hold(lock);
          this.status = 'other-tab';
          decided();
          // Take over when the other tab closes.
          void navigator.locks.request(LOCK_NAME, async (later) => {
            this.status = 'loading';
            return hold(later);
          });
        })
        .catch((e: unknown) => {
          this.#fail(e);
          decided();
        });
    });
  }

  async #open(): Promise<void> {
    try {
      this.#client = await UserDbClient.start({ onFail: (e) => this.#fail(e) });
      this.status = 'ready';
    } catch (e) {
      this.#fail(e);
    }
  }

  #fail(e: unknown): void {
    this.error = e instanceof Error ? e.message : String(e);
    this.status = 'error';
  }

  async call<M extends RepoMethod>(method: M, ...args: RepoArgs<M>): Promise<RepoResult<M>> {
    if (!this.#client) throw new Error('User DB is not open');
    const value = await this.#client.call(method, ...args);
    if (WRITE_METHODS.has(method)) this.ownChanges++;
    if (WRITE_METHODS.has(method) || (MERGE_METHODS.has(method) && value === true)) this.revision++;
    return value;
  }
}

export const userDb = new UserDbState();

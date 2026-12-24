// The app's user DB: screens call the repository through the worker. Tabs take turns with it (share.ts).
import type { RepoArgs, RepoResult } from './client.ts';
import { MERGE_METHODS, WRITE_METHODS, type RepoMethod } from './protocol.ts';
import { SharedUserDb } from './share.ts';

export type UserDbStatus = 'idle' | 'loading' | 'ready' | 'other-tab' | 'unsupported' | 'error';

class UserDbState {
  /** Stays `ready` while another tab has its turn: a call then waits until the database is back. */
  status = $state<UserDbStatus>('idle');
  error = $state<string | undefined>(undefined);
  /** Bumped after every write so screens re-query. */
  revision = $state(0);
  /** Bumped after every write of the user, and not after what sync brings in. */
  ownChanges = $state(0);
  /** Bumped when another tab had the database, and may have changed anything. */
  otherTabs = $state(0);
  /** Set by sync: a round must not lose the database halfway. */
  busy: () => boolean = () => false;
  #db: SharedUserDb | undefined;
  #opened = false;

  async start(): Promise<void> {
    if (this.#db) return;
    if (typeof navigator === 'undefined' || !navigator.locks || !navigator.storage?.getDirectory) {
      this.status = 'unsupported';
      return;
    }
    this.status = 'loading';
    this.#db = new SharedUserDb({
      busy: () => this.busy(),
      onWait: () => (this.status = 'other-tab'),
      onOpen: (changed) => {
        this.status = 'ready';
        const first = !this.#opened;
        this.#opened = true;
        if (first || !changed) return;
        this.otherTabs++;
        this.revision++;
      },
      onError: (e) => {
        this.error = e instanceof Error ? e.message : String(e);
        this.status = 'error';
      }
    });
    await this.#db.open().catch(() => {});
  }

  async call<M extends RepoMethod>(method: M, ...args: RepoArgs<M>): Promise<RepoResult<M>> {
    if (!this.#db) throw new Error('User DB is not open');
    const value = await this.#db.run((client) => client.call(method, ...args));
    if (WRITE_METHODS.has(method)) this.ownChanges++;
    if (WRITE_METHODS.has(method) || (MERGE_METHODS.has(method) && value === true)) this.revision++;
    return value;
  }
}

export const userDb = new UserDbState();

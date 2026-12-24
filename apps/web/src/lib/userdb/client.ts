// The page's side of the user-DB worker: typed calls over postMessage.
import { CLOSE, type ReadyMessage, type RepoMethod, type Request, type Response } from './protocol.ts';
import type { UserRepo } from './repo.ts';

export type RepoArgs<M extends RepoMethod> = Parameters<UserRepo[M]>;
export type RepoResult<M extends RepoMethod> = ReturnType<UserRepo[M]>;

export interface StartOptions {
  /** Creates the worker; tests pass a fake. */
  createWorker?: () => Worker;
  /** Called once if the worker dies after it was ready. */
  onFail?: (error: Error) => void;
}

/** Ending the worker frees the files too, only less promptly. */
const CLOSE_LIMIT = 1_000;

const defaultWorker = () => new Worker(new URL('./worker.ts', import.meta.url), { type: 'module' });

export class UserDbClient {
  readonly #worker: Worker;
  readonly #pending = new Map<number, { resolve: (v: unknown) => void; reject: (e: Error) => void }>();
  #nextId = 1;
  #failed: Error | undefined;

  private constructor(worker: Worker) {
    this.#worker = worker;
  }

  /** Starts the worker and resolves once the database is open and migrated. */
  static start({ createWorker = defaultWorker, onFail }: StartOptions = {}): Promise<UserDbClient> {
    const worker = createWorker();
    const client = new UserDbClient(worker);
    return new Promise((resolve, reject) => {
      worker.onerror = (e) => reject(new Error(e.message || 'User DB worker failed'));
      worker.onmessage = (event: MessageEvent<ReadyMessage>) => {
        if (event.data.ready) {
          worker.onmessage = (ev: MessageEvent<Response>) => client.#settle(ev.data);
          worker.onerror = (e) => client.#fail(new Error(e.message || 'User DB worker failed'), onFail);
          worker.onmessageerror = () => client.#fail(new Error('User DB worker sent an unreadable reply'), onFail);
          resolve(client);
        } else {
          worker.terminate();
          reject(new Error(event.data.error));
        }
      };
    });
  }

  /** The worker is gone: settle everything that waits on it and refuse new calls. */
  #fail(error: Error, onFail: ((error: Error) => void) | undefined): void {
    if (this.#failed) return;
    this.#failed = error;
    for (const { reject } of this.#pending.values()) reject(error);
    this.#pending.clear();
    this.#worker.terminate();
    onFail?.(error);
  }

  /** Closes the database and ends the worker. Call it when no call waits. */
  async close(): Promise<void> {
    if (this.#failed) return;
    this.#failed = new Error('User DB is closed');
    await new Promise<void>((resolve) => {
      const late = setTimeout(resolve, CLOSE_LIMIT);
      this.#worker.onerror = null;
      this.#worker.onmessage = (event: MessageEvent<unknown>) => {
        if (event.data !== CLOSE) return;
        clearTimeout(late);
        resolve();
      };
      this.#worker.postMessage(CLOSE);
    });
    this.#worker.terminate();
  }

  #settle(res: Response): void {
    const pending = this.#pending.get(res.id);
    if (!pending) return;
    this.#pending.delete(res.id);
    if (res.ok) pending.resolve(res.value);
    else pending.reject(new Error(res.error));
  }

  call<M extends RepoMethod>(method: M, ...args: RepoArgs<M>): Promise<RepoResult<M>> {
    if (this.#failed) return Promise.reject(this.#failed);
    const id = this.#nextId++;
    return new Promise((resolve, reject) => {
      this.#pending.set(id, { resolve: resolve as (v: unknown) => void, reject });
      this.#worker.postMessage({ id, method, args } satisfies Request);
    });
  }
}

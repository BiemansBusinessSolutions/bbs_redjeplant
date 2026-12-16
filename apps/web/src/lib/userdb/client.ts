// The page's side of the user-DB worker: typed calls over postMessage.
import type { ReadyMessage, RepoMethod, Request, Response } from './protocol.ts';
import type { UserRepo } from './repo.ts';

export type RepoArgs<M extends RepoMethod> = Parameters<UserRepo[M]>;
export type RepoResult<M extends RepoMethod> = ReturnType<UserRepo[M]>;

export class UserDbClient {
  readonly #worker: Worker;
  readonly #pending = new Map<number, { resolve: (v: unknown) => void; reject: (e: Error) => void }>();
  #nextId = 1;

  private constructor(worker: Worker) {
    this.#worker = worker;
  }

  /** Starts the worker and resolves once the database is open and migrated. */
  static start(): Promise<UserDbClient> {
    const worker = new Worker(new URL('./worker.ts', import.meta.url), { type: 'module' });
    const client = new UserDbClient(worker);
    return new Promise((resolve, reject) => {
      worker.onerror = (e) => reject(new Error(e.message || 'User DB worker failed'));
      worker.onmessage = (event: MessageEvent<ReadyMessage>) => {
        if (event.data.ready) {
          worker.onmessage = (ev: MessageEvent<Response>) => client.#settle(ev.data);
          resolve(client);
        } else {
          worker.terminate();
          reject(new Error(event.data.error));
        }
      };
    });
  }

  #settle(res: Response): void {
    const pending = this.#pending.get(res.id);
    if (!pending) return;
    this.#pending.delete(res.id);
    if (res.ok) pending.resolve(res.value);
    else pending.reject(new Error(res.error));
  }

  call<M extends RepoMethod>(method: M, ...args: RepoArgs<M>): Promise<RepoResult<M>> {
    const id = this.#nextId++;
    return new Promise((resolve, reject) => {
      this.#pending.set(id, { resolve: resolve as (v: unknown) => void, reject });
      this.#worker.postMessage({ id, method, args } satisfies Request);
    });
  }
}

// Dedicated worker that owns the user DB: SQLite WASM on the opfs-sahpool VFS (no COOP/COEP needed).
// Only one tab may run it at a time (index.svelte.ts takes a Web Lock first): OPFS access handles are exclusive.
import sqlite3InitModule from '@sqlite.org/sqlite-wasm';
import { runMigrations } from './migrate.ts';
import { LOCK, MIGRATIONS } from './migrations.ts';
import { handleRequest, type ReadyMessage, type Request } from './protocol.ts';
import { UserRepo } from './repo.ts';

const post = (message: unknown) => (self as unknown as Worker).postMessage(message);

async function open(): Promise<UserRepo> {
  const sqlite3 = await sqlite3InitModule();
  const pool = await sqlite3.installOpfsSAHPoolVfs({ name: 'rjp-user' });
  const db = new pool.OpfsSAHPoolDb('/user.db');
  await runMigrations(db, MIGRATIONS, LOCK);
  return UserRepo.open(db);
}

open().then(
  (repo) => {
    self.onmessage = (event: MessageEvent<Request>) => post(handleRequest(repo, event.data));
    post({ ready: true } satisfies ReadyMessage);
  },
  (e: unknown) => post({ ready: false, error: e instanceof Error ? e.message : String(e) } satisfies ReadyMessage)
);

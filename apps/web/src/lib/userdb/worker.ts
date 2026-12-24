// Dedicated worker that owns the user DB: SQLite WASM on the opfs-sahpool VFS (no COOP/COEP needed).
// Only one tab may run it at a time (share.ts takes a Web Lock first): OPFS access handles are exclusive.
import sqlite3InitModule from '@sqlite.org/sqlite-wasm';
import { runMigrations } from './migrate.ts';
import { LOCK, MIGRATIONS } from './migrations.ts';
import { CLOSE, handleRequest, type ReadyMessage, type Request } from './protocol.ts';
import { UserRepo } from './repo.ts';

const post = (message: unknown) => (self as unknown as Worker).postMessage(message);

async function open(): Promise<{ repo: UserRepo; close: () => void }> {
  const sqlite3 = await sqlite3InitModule();
  const pool = await sqlite3.installOpfsSAHPoolVfs({ name: 'rjp-user' });
  const db = new pool.OpfsSAHPoolDb('/user.db');
  await runMigrations(db, MIGRATIONS, LOCK);
  return {
    repo: UserRepo.open(db),
    close: () => {
      db.close();
      // Lets go of the files, for the next tab.
      pool.pauseVfs();
    }
  };
}

open().then(
  ({ repo, close }) => {
    self.onmessage = (event: MessageEvent<Request | typeof CLOSE>) => {
      if (event.data !== CLOSE) return post(handleRequest(repo, event.data));
      try {
        close();
      } finally {
        post(CLOSE);
      }
    };
    post({ ready: true } satisfies ReadyMessage);
  },
  (e: unknown) => post({ ready: false, error: e instanceof Error ? e.message : String(e) } satisfies ReadyMessage)
);

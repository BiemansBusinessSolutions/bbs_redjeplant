// Runs the shared user-DB migrations (shared/user-db/migrations) after checking them against the lock.
import type { Database } from '@sqlite.org/sqlite-wasm';

export type Migration = { name: string; sql: string };

export class MigrationIntegrityError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'MigrationIntegrityError';
  }
}

async function sha256Hex(text: string): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text));
  return Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, '0')).join('');
}

/** Throws MigrationIntegrityError unless the files and the lock name the same migrations with the same bytes. */
async function verify(migrations: Migration[], lock: Record<string, string>): Promise<void> {
  const names = new Set(migrations.map((m) => m.name));
  for (const name of Object.keys(lock)) {
    if (!names.has(name)) throw new MigrationIntegrityError(`Migration ${name} is in the lock but its file is missing`);
  }
  for (const m of migrations) {
    const expected = lock[m.name];
    if (expected === undefined) throw new MigrationIntegrityError(`Migration ${m.name} has no lock entry`);
    if ((await sha256Hex(m.sql)) !== expected) {
      throw new MigrationIntegrityError(`Migration ${m.name} does not match its SHA-256 in the lock`);
    }
  }
}

/** Applies the not-yet-applied migrations in name order; returns the names it applied. */
export async function runMigrations(db: Database, migrations: Migration[], lock: Record<string, string>): Promise<string[]> {
  await verify(migrations, lock);
  db.exec('PRAGMA foreign_keys = ON');
  // Platform bookkeeping, not a shared migration (shared/user-db/README.md).
  db.exec('CREATE TABLE IF NOT EXISTS rjp_migration (name TEXT PRIMARY KEY, applied_at TEXT NOT NULL) STRICT');
  const applied = new Set(db.selectValues('SELECT name FROM rjp_migration') as string[]);
  const done: string[] = [];
  for (const m of [...migrations].sort((a, b) => (a.name < b.name ? -1 : a.name > b.name ? 1 : 0))) {
    if (applied.has(m.name)) continue;
    db.transaction((tx) => {
      tx.exec(m.sql);
      tx.exec({ sql: 'INSERT INTO rjp_migration (name, applied_at) VALUES (?, ?)', bind: [m.name, new Date().toISOString()] });
    });
    done.push(m.name);
  }
  return done;
}

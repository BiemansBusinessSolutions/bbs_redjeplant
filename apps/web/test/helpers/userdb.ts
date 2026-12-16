// An in-memory user DB with the real shared migrations applied (read from disk, checked against the lock).
import { readdirSync, readFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import sqlite3InitModule, { type Database } from '@sqlite.org/sqlite-wasm';
import { runMigrations, type Migration } from '../../src/lib/userdb/migrate.ts';

const userDbDir = resolve(import.meta.dirname, '../../../../shared/user-db');

export function diskMigrations(): { migrations: Migration[]; lock: Record<string, string> } {
  const dir = join(userDbDir, 'migrations');
  const migrations = readdirSync(dir)
    .filter((f) => f.endsWith('.sql'))
    .sort()
    .map((name) => ({ name, sql: readFileSync(join(dir, name), 'utf8') }));
  const lock = JSON.parse(readFileSync(join(userDbDir, 'migrations.lock.json'), 'utf8')) as Record<string, string>;
  return { migrations, lock };
}

export async function emptyDb(): Promise<Database> {
  const sqlite3 = await sqlite3InitModule();
  return new sqlite3.oo1.DB();
}

export async function openMemoryUserDb(): Promise<Database> {
  const db = await emptyDb();
  const { migrations, lock } = diskMigrations();
  await runMigrations(db, migrations, lock);
  return db;
}

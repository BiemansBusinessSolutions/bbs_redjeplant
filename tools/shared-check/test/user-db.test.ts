import { createHash } from 'node:crypto';
import { readdirSync, readFileSync } from 'node:fs';
import Database from 'better-sqlite3';
import { describe, expect, it } from 'vitest';
import { sharedPath } from '../src/paths.ts';

const migrationsDir = sharedPath('user-db', 'migrations');
const migrationFiles = (): string[] =>
  readdirSync(migrationsDir).filter((f) => f.endsWith('.sql')).sort();

function openMigrated(): Database.Database {
  const db = new Database(':memory:');
  db.pragma('foreign_keys = ON');
  for (const file of migrationFiles()) db.exec(readFileSync(`${migrationsDir}/${file}`, 'utf8'));
  return db;
}

const PLANT_ID = '01a27998-d2ba-76e8-a28f-e7d152df59ba';
const NOW = '2026-12-15T10:33:00.000Z';
const HLC = `1797328380000-0000-${PLANT_ID}`;

function insertPlant(db: Database.Database, id: string): void {
  db.prepare(
    'INSERT INTO plant (id, created_at, updated_at, hlc) VALUES (?, ?, ?, ?)',
  ).run(id, NOW, NOW, HLC);
}

function insertCareEvent(db: Database.Database, plantId: string, type: string,
  occurredAt = '2026-01-30T00:30:00+01:00'): void {
  db.prepare(
    `INSERT INTO care_event (id, plant_id, type, occurred_at, created_at, updated_at, hlc)
     VALUES (?, ?, ?, ?, ?, ?, ?)`,
  ).run('01a27998-d2ba-76e8-a28f-e7d152df59bb', plantId, type, occurredAt, NOW, NOW, HLC);
}

const MALFORMED_IDS = [
  '------------------------------------',
  'zzzzzzzz-zzzz-zzzz-zzzz-zzzzzzzzzzzz',
  '01a27998d2ba76e8a28fe7d152df59ba____',
  ' 1a27998-d2ba-76e8-a28f-e7d152df59ba',
];

describe('user DB migrations', () => {
  it('migrations apply cleanly', () => {
    const db = openMigrated();
    expect(migrationFiles().length).toBeGreaterThan(0);
    expect(db.pragma('foreign_key_check')).toEqual([]);
  });

  it('rejects uppercase id', () => {
    const db = openMigrated();
    expect(() => insertPlant(db, PLANT_ID.toUpperCase())).toThrow(/CHECK constraint/);
  });

  it('rejects short id', () => {
    const db = openMigrated();
    expect(() => insertPlant(db, '01a27998')).toThrow(/CHECK constraint/);
  });

  it('rejects malformed ids of the right length', () => {
    const db = openMigrated();
    for (const id of MALFORMED_IDS) expect(() => insertPlant(db, id), JSON.stringify(id)).toThrow(/CHECK constraint/);
  });

  it('sync_meta takes the synced tables only', () => {
    const db = openMigrated();
    const add = db.prepare('INSERT INTO sync_meta (record_id, table_name, server_version, synced_hlc) VALUES (?, ?, 1, ?)');
    add.run(PLANT_ID, 'plant', HLC);
    expect(() => add.run('x', 'setting', HLC)).toThrow(/CHECK constraint/);
  });

  it('occurred_at must carry a time and an offset', () => {
    for (const bad of ['2026-01-30', '2026-01-30T00:30:00', '30-01-2026T00:30:00+01:00']) {
      const db = openMigrated();
      insertPlant(db, PLANT_ID);
      expect(() => insertCareEvent(db, PLANT_ID, 'watered', bad), bad).toThrow(/CHECK constraint/);
    }
    for (const good of ['2026-01-30T00:30:00+01:00', '2026-01-30T00:30:00.250-05:00', '2026-01-30T00:30:00Z']) {
      const db = openMigrated();
      insertPlant(db, PLANT_ID);
      expect(() => insertCareEvent(db, PLANT_ID, 'watered', good), good).not.toThrow();
    }
  });

  it('rejects unknown care_event type', () => {
    const db = openMigrated();
    insertPlant(db, PLANT_ID);
    expect(() => insertCareEvent(db, PLANT_ID, 'watering')).toThrow(/CHECK constraint/);
  });

  it('accepts a valid care_event', () => {
    const db = openMigrated();
    insertPlant(db, PLANT_ID);
    expect(() => insertCareEvent(db, PLANT_ID, 'watered')).not.toThrow();
  });

  it('rejects care_event for missing plant', () => {
    const db = openMigrated();
    expect(() => insertCareEvent(db, PLANT_ID, 'watered')).toThrow(/FOREIGN KEY/);
  });

  it('lock file matches', () => {
    const lock = JSON.parse(
      readFileSync(sharedPath('user-db', 'migrations.lock.json'), 'utf8'),
    ) as Record<string, string>;
    const files = migrationFiles();
    expect(Object.keys(lock).sort()).toEqual(files);
    for (const file of files) {
      const hash = createHash('sha256').update(readFileSync(`${migrationsDir}/${file}`)).digest('hex');
      expect(lock[file], `${file} was changed after being locked`).toBe(hash);
    }
  });
});

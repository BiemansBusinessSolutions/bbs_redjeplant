import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import { MigrationIntegrityError, runMigrations } from '../src/lib/userdb/migrate.ts';
import { HlcClock, uuidv7 } from '../src/lib/userdb/ids.ts';
import { formatLocal, nowUtc } from '../src/lib/userdb/time.ts';
import { diskMigrations, emptyDb } from './helpers/userdb.ts';

const v7 = new RegExp(
  JSON.parse(readFileSync(resolve(import.meta.dirname, '../../../shared/conformance/ids/uuidv7-format.json'), 'utf8')).pattern
);

const tableExists = (db: Awaited<ReturnType<typeof emptyDb>>, name: string) =>
  db.selectValue("SELECT count(*) FROM sqlite_master WHERE type = 'table' AND name = ?", [name]) === 1;

describe('runMigrations', () => {
  it('applies the shared migrations once', async () => {
    const db = await emptyDb();
    const { migrations, lock } = diskMigrations();
    expect(await runMigrations(db, migrations, lock)).toEqual(['0001_init.sql', '0002_plant_look.sql', '0003_watering.sql', '0004_plant_photo.sql', '0005_plant_check.sql', '0006_plant_cutout.sql', '0007_sync.sql', '0008_decoration_colour.sql']);
    expect(await runMigrations(db, migrations, lock)).toEqual([]);
    expect(db.selectValue('SELECT count(*) FROM rjp_migration')).toBe(8);
    expect(tableExists(db, 'plant')).toBe(true);
  });

  it('keeps the care log when its table is made again', async () => {
    const db = await emptyDb();
    const { migrations, lock } = diskMigrations();
    const first = migrations.slice(0, 2);
    await runMigrations(db, first, Object.fromEntries(first.map((m) => [m.name, lock[m.name]!])));
    const id = '01a27998-0000-7000-8000-000000000001';
    db.exec(`INSERT INTO plant (id, created_at, updated_at, hlc) VALUES ('${id}', 'c', 'u', 'h')`);
    db.exec(`INSERT INTO care_event VALUES ('${id}', '${id}', 'watered', '2026-01-30T00:30:00+01:00', 'note', 'c', 'u', 'd', 'h')`);
    const before = db.selectObject('SELECT * FROM care_event');
    expect(await runMigrations(db, migrations, lock)).toEqual(['0003_watering.sql', '0004_plant_photo.sql', '0005_plant_check.sql', '0006_plant_cutout.sql', '0007_sync.sql', '0008_decoration_colour.sql']);
    expect(db.selectObject('SELECT * FROM care_event')).toEqual(before);
    expect(db.selectValue("SELECT count(*) FROM sqlite_master WHERE name = 'care_event_plant_type_time'")).toBe(1);
  });

  it('enables foreign keys', async () => {
    const db = await emptyDb();
    const { migrations, lock } = diskMigrations();
    await runMigrations(db, migrations, lock);
    expect(db.selectValue('PRAGMA foreign_keys')).toBe(1);
  });

  it('refuses a migration whose bytes differ from the lock', async () => {
    const db = await emptyDb();
    const { migrations, lock } = diskMigrations();
    const changed = migrations.map((m) => ({ ...m, sql: m.sql + ' ' }));
    const run = runMigrations(db, changed, lock);
    await expect(run).rejects.toBeInstanceOf(MigrationIntegrityError);
    await expect(run).rejects.toThrow(/0001_init\.sql/);
    expect(tableExists(db, 'plant')).toBe(false);
  });

  it('refuses a lock entry without a file', async () => {
    const db = await emptyDb();
    const { migrations, lock } = diskMigrations();
    const run = runMigrations(db, migrations, { ...lock, '0002_x.sql': '00'.repeat(32) });
    await expect(run).rejects.toBeInstanceOf(MigrationIntegrityError);
    await expect(run).rejects.toThrow(/0002_x\.sql/);
    expect(tableExists(db, 'plant')).toBe(false);
  });

  it('refuses a file without a lock entry', async () => {
    const db = await emptyDb();
    const { migrations, lock } = diskMigrations();
    const run = runMigrations(db, [...migrations, { name: '0002_y.sql', sql: 'SELECT 1;' }], lock);
    await expect(run).rejects.toThrow(/0002_y\.sql/);
  });
});

describe('uuidv7', () => {
  it('matches the v7 format', () => {
    expect(uuidv7()).toMatch(v7);
  });

  it('differs within the same millisecond', () => {
    expect(uuidv7(1_797_328_380_000)).not.toBe(uuidv7(1_797_328_380_000));
  });

  it('sorts by time', () => {
    const ids = [1, 2, 1000, 1_797_328_380_000].map((ms) => uuidv7(ms));
    expect([...ids].sort()).toEqual(ids);
  });
});

describe('HlcClock', () => {
  const dev = '01a27998-d2ba-76e8-a28f-e7d152df59ba';

  it('increments the counter within one millisecond', () => {
    const clock = new HlcClock(dev, undefined, () => 1_797_328_380_000);
    expect(clock.tick()).toBe(`1797328380000-0000-${dev}`);
    expect(clock.tick()).toBe(`1797328380000-0001-${dev}`);
  });

  it('keeps the last millisecond when the clock goes back', () => {
    let now = 1_797_328_380_000;
    const clock = new HlcClock(dev, undefined, () => now);
    const a = clock.tick();
    now -= 5000;
    const b = clock.tick();
    expect(b).toBe(`1797328380000-0001-${dev}`);
    expect(b > a).toBe(true);
  });

  it('continues after a stored hlc', () => {
    const clock = new HlcClock(dev, `1797328380000-00ff-${dev}`, () => 1_797_328_380_000);
    expect(clock.tick()).toBe(`1797328380000-0100-${dev}`);
  });

  it('resets the counter when time advances and always sorts upward', () => {
    let now = 1_797_328_380_000;
    const clock = new HlcClock(dev, undefined, () => now);
    const seen: string[] = [];
    for (const step of [0, 0, 1, 0, -3, 10]) {
      now += step;
      seen.push(clock.tick());
    }
    expect(seen[2]).toBe(`1797328380001-0000-${dev}`);
    for (let i = 1; i < seen.length; i++) expect(seen[i]! > seen[i - 1]!).toBe(true);
  });
});

describe('time', () => {
  it('formats local time with the offset of that moment', () => {
    expect(formatLocal(new Date('2026-01-29T23:30:00Z'), 60)).toBe('2026-01-30T00:30:00+01:00');
    expect(formatLocal(new Date('2026-07-01T22:15:00Z'), 120)).toBe('2026-07-02T00:15:00+02:00');
    expect(formatLocal(new Date('2026-07-01T12:00:00Z'), -150)).toBe('2026-07-01T09:30:00-02:30');
  });

  it('formats record timestamps in UTC with milliseconds', () => {
    expect(nowUtc(new Date('2026-12-15T10:33:00Z'))).toBe('2026-12-15T10:33:00.000Z');
  });
});

describe('bundled migrations', () => {
  it('match the files and lock on disk', async () => {
    const { MIGRATIONS, LOCK } = await import('../src/lib/userdb/migrations.ts');
    const { migrations, lock } = diskMigrations();
    expect(MIGRATIONS).toEqual(migrations);
    expect(LOCK).toEqual(lock);
  });
});

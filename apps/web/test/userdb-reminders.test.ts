import vectors from '../../../shared/conformance/backup/backup.json' with { type: 'json' };
import { beforeEach, describe, expect, it } from 'vitest';
import type { Database } from '@sqlite.org/sqlite-wasm';
import { ImportError, validateExport } from '../src/lib/userdb/backup.ts';
import { UserRepo } from '../src/lib/userdb/repo.ts';
import { addDays } from '../src/lib/userdb/time.ts';
import { openMemoryUserDb } from './helpers/userdb.ts';

const SPECIES = '01a27998-d2ba-76e8-a28f-e7d152df59ba';
// A fixed local "now": 1 February 2026, 12:00 local time.
const NOW = () => new Date(2026, 1, 1, 12, 0);

let db: Database;
let repo: UserRepo;
beforeEach(async () => {
  db = await openMemoryUserDb();
  repo = UserRepo.open(db, NOW);
});

describe('addDays', () => {
  it('crosses month and year ends', () => {
    expect(addDays('2026-01-30', 7)).toBe('2026-02-06');
    expect(addDays('2025-12-31', 1)).toBe('2026-01-01');
    expect(addDays('2028-02-28', 1)).toBe('2028-02-29');
  });
});

describe('reminders', () => {
  it('is due today when nothing was logged yet', () => {
    const plant = repo.addPlant({ speciesId: SPECIES });
    repo.setReminder(plant, 'water', 7);
    expect(repo.listReminders(plant)).toMatchObject([{ kind: 'water', intervalDays: 7, nextDueAt: '2026-02-01' }]);
  });

  it('follows the care log, and undo moves it back', () => {
    const plant = repo.addPlant({ speciesId: SPECIES });
    repo.setReminder(plant, 'water', 7);
    const e = repo.logCare(plant, 'watered', '2026-01-30T00:30:00+01:00');
    expect(repo.listReminders(plant)[0]!.nextDueAt).toBe('2026-02-06');
    repo.logCare(plant, 'fertilised', '2026-01-31T09:00:00+01:00');
    expect(repo.listReminders(plant)[0]!.nextDueAt).toBe('2026-02-06');
    repo.deleteCareEvent(e);
    expect(repo.listReminders(plant)[0]!.nextDueAt).toBe('2026-02-01');
    repo.restoreCareEvent(e);
    expect(repo.listReminders(plant)[0]!.nextDueAt).toBe('2026-02-06');
  });

  it('counts care that is logged afterwards by its own date', () => {
    const plant = repo.addPlant({ speciesId: SPECIES });
    repo.setReminder(plant, 'water', 7);
    repo.logCare(plant, 'watered', '2026-01-28T08:00:00+01:00');
    expect(repo.listReminders(plant)[0]!.nextDueAt).toBe('2026-02-04');
    // Older than the last one: that still decides.
    repo.logCare(plant, 'watered', '2026-01-20T08:00:00+01:00');
    expect(repo.listReminders(plant)[0]!.nextDueAt).toBe('2026-02-04');
    expect(repo.listCareEvents(plant).map((e) => e.occurredAt.slice(0, 10))).toEqual(['2026-01-28', '2026-01-20']);
  });

  it('changing the interval keeps one reminder per kind', () => {
    const plant = repo.addPlant({ speciesId: SPECIES });
    repo.logCare(plant, 'watered', '2026-01-30T08:00:00+01:00');
    const a = repo.setReminder(plant, 'water', 7);
    const b = repo.setReminder(plant, 'water', 10);
    expect(b).toBe(a);
    expect(repo.listReminders(plant)).toMatchObject([{ intervalDays: 10, nextDueAt: '2026-02-09' }]);
  });

  it('asks again two days after the soil was still wet, until the next watering', () => {
    const plant = repo.addPlant({ speciesId: SPECIES });
    repo.logCare(plant, 'watered', '2026-01-24T08:00:00+01:00');
    repo.setReminder(plant, 'water', 7);
    repo.setReminder(plant, 'repot', 365);
    const e = repo.logCare(plant, 'soil_wet', '2026-01-31T08:00:00+01:00');
    const due = () => repo.listReminders(plant).find((r) => r.kind === 'water')!.nextDueAt;
    expect(due()).toBe('2026-02-02');
    expect(repo.getPlant(plant)!.lastWetAt).toBe('2026-01-31T08:00:00+01:00');
    repo.deleteCareEvent(e);
    expect(due()).toBe('2026-01-31');
    repo.restoreCareEvent(e);
    repo.logCare(plant, 'watered', '2026-02-02T08:00:00+01:00');
    expect(due()).toBe('2026-02-09');
  });

  it('a chosen rhythm moves the water reminder, and only that one', () => {
    const plant = repo.addPlant({ speciesId: SPECIES });
    repo.logCare(plant, 'watered', '2026-01-30T08:00:00+01:00');
    repo.setRhythm(plant, 9, 9);
    expect(repo.getPlant(plant)).toMatchObject({ waterIntervalDays: 9, rhythmSince: NOW().toISOString() });
    expect(repo.listReminders(plant)).toEqual([]);
    repo.setReminder(plant, 'water', 9);
    repo.setReminder(plant, 'repot', 365);
    repo.setRhythm(plant, null, 7);
    expect(repo.getPlant(plant)!.waterIntervalDays).toBeNull();
    expect(repo.listReminders(plant)).toMatchObject([{ kind: 'repot', intervalDays: 365 }, { kind: 'water', intervalDays: 7, nextDueAt: '2026-02-06' }]);
    expect(() => repo.setRhythm(plant, 0, 0)).toThrow();
  });

  it('remembers when the rhythm was kept or changed by hand', () => {
    const plant = repo.addPlant({ speciesId: SPECIES });
    repo.setReminder(plant, 'water', 7);
    repo.setReminder(plant, 'water', 7);
    expect(repo.getPlant(plant)!.rhythmSince).toBeNull();
    repo.setReminder(plant, 'water', 8);
    expect(repo.getPlant(plant)!.rhythmSince).toBe(NOW().toISOString());
    const other = repo.addPlant({ speciesId: SPECIES });
    repo.keepRhythm(other);
    expect(repo.getPlant(other)).toMatchObject({ waterIntervalDays: null, rhythmSince: NOW().toISOString() });
  });

  it('goes away with deleteReminder and with the plant', () => {
    const plant = repo.addPlant({ speciesId: SPECIES });
    repo.setReminder(plant, 'water', 7);
    repo.setReminder(plant, 'repot', 365);
    repo.deleteReminder(plant, 'water');
    expect(repo.listReminders(plant).map((r) => r.kind)).toEqual(['repot']);
    repo.deletePlant(plant);
    expect(repo.listReminders()).toEqual([]);
    expect(db.selectValue('SELECT count(*) FROM reminder WHERE deleted_at IS NULL')).toBe(0);
  });

  it('refuses bad intervals and unknown plants', () => {
    const plant = repo.addPlant({ speciesId: SPECIES });
    expect(() => repo.setReminder(plant, 'water', 0)).toThrow();
    expect(() => repo.setReminder(plant, 'water', 1.5)).toThrow();
    expect(() => repo.setReminder('01a27998-d2ba-76e8-a28f-e7d152df59bb', 'water', 7)).toThrow();
  });
});

describe('export and import', () => {
  const live = (r: UserRepo) => ({
    plants: r.listPlants().map((p) => [p.id, p.nickname]),
    events: r.listPlants().flatMap((p) => r.listCareEvents(p.id).map((e) => [e.id, e.occurredAt])),
    reminders: r.listReminders().map((x) => [x.id, x.nextDueAt])
  });

  it('round-trips into a fresh database', async () => {
    const plant = repo.addPlant({ speciesId: SPECIES, nickname: 'Fikkie' });
    repo.logCare(plant, 'watered', '2026-01-30T00:30:00+01:00');
    repo.setReminder(plant, 'water', 7);
    const gone = repo.addPlant({ speciesId: null });
    repo.deletePlant(gone);
    const file = JSON.parse(JSON.stringify(repo.exportData()));

    const other = UserRepo.open(await openMemoryUserDb(), NOW);
    expect(other.importData(file)).toEqual({ inserted: 4, updated: 0, skipped: 0 });
    expect(live(other)).toEqual(live(repo));
    // Importing the same file again changes nothing.
    expect(other.importData(file)).toEqual({ inserted: 0, updated: 0, skipped: 4 });
  });

  it('never exports the device id or sync state', () => {
    const file = JSON.stringify(repo.exportData());
    const deviceId = String(db.selectValue("SELECT value FROM setting WHERE key = 'device_id'"));
    expect(file).not.toContain(deviceId.slice(-12));
    expect(Object.keys(repo.exportData())).not.toContain('setting');
    expect(Object.keys(repo.exportData())).not.toContain('sync_meta');
  });

  it('an old backup does not bring back a plant deleted later', () => {
    const plant = repo.addPlant({ speciesId: SPECIES });
    const backup = JSON.parse(JSON.stringify(repo.exportData()));
    repo.deletePlant(plant);
    expect(repo.importData(backup)).toMatchObject({ updated: 0 });
    expect(repo.listPlants()).toEqual([]);
  });

  it('a newer deletion in the backup wins', async () => {
    const plant = repo.addPlant({ speciesId: SPECIES });
    const other = UserRepo.open(await openMemoryUserDb(), NOW);
    other.importData(JSON.parse(JSON.stringify(repo.exportData())));
    other.deletePlant(plant);
    expect(repo.importData(JSON.parse(JSON.stringify(other.exportData())))).toMatchObject({ updated: 1 });
    expect(repo.listPlants()).toEqual([]);
  });

  it('refuses an invalid file and changes nothing', () => {
    const plant = repo.addPlant({ speciesId: SPECIES });
    const file = JSON.parse(JSON.stringify(repo.exportData()));
    repo.deletePlant(plant);
    const before = JSON.stringify(repo.exportData().plant);
    for (const bad of [
      { ...file, plant: [{ ...file.plant[0], id: 'NOT-A-UUID' }] },
      { ...file, care_event: [{ id: plant, plant_id: plant, type: 'danced' }] },
      { ...file, version: 2 },
      { ...file, migrations: ['9999_future.sql'] },
      { ...file, plant: [{ ...file.plant[0], hlc: 'x' }] },
      'not json at all',
      null
    ]) {
      expect(() => repo.importData(bad)).toThrow(ImportError);
    }
    expect(JSON.stringify(repo.exportData().plant)).toBe(before);
  });

  it('writes after an import sort above every imported hlc', async () => {
    // A backup from a device whose clock ran far ahead.
    const ahead = UserRepo.open(await openMemoryUserDb(), () => new Date(2030, 0, 1));
    ahead.addPlant({ speciesId: SPECIES });
    const file = JSON.parse(JSON.stringify(ahead.exportData()));
    repo.importData(file);
    const id = repo.addPlant({ speciesId: null });
    const hlc = String(db.selectValue('SELECT hlc FROM plant WHERE id = ?', [id]));
    expect(hlc > String(file.plant[0].hlc)).toBe(true);
  });

  it('skips events whose plant is missing everywhere', async () => {
    const plant = repo.addPlant({ speciesId: SPECIES });
    repo.logCare(plant, 'watered', '2026-01-30T08:00:00+01:00');
    const file = JSON.parse(JSON.stringify(repo.exportData()));
    file.plant = [];
    const other = UserRepo.open(await openMemoryUserDb(), NOW);
    expect(other.importData(file)).toEqual({ inserted: 0, updated: 0, skipped: 1 });
  });
});

describe('validateExport', () => {
  it('treats missing optional columns as null', () => {
    const doc = validateExport({
      format: 'redjeplant-export', version: 1, migrations: ['0001_init.sql'],
      plant: [{ id: SPECIES, created_at: '2026-01-01T00:00:00.000Z', updated_at: '2026-01-01T00:00:00.000Z', hlc: `1767225600000-0000-${SPECIES}` }]
    }, ['0001_init.sql']);
    expect(doc.plant[0]).toMatchObject({ nickname: null, species_id: null, deleted_at: null });
  });
});

describe('the shared backup vectors', () => {
  it('restores the valid file', async () => {
    const repo = UserRepo.open(await openMemoryUserDb(), NOW);
    expect(repo.importData(structuredClone(vectors.valid))).toEqual(vectors.restored);
    expect(repo.listPlants().map((p) => p.nickname)).toEqual(['Fikkie']);
  });

  it.each(vectors.invalid)('refuses $name', async ({ path, value, error }) => {
    const repo = UserRepo.open(await openMemoryUserDb(), NOW);
    const doc: unknown = structuredClone(vectors.valid);
    let at = doc as Record<string | number, unknown>;
    for (const key of path.slice(0, -1)) at = at[key] as Record<string | number, unknown>;
    at[path.at(-1)!] = value;
    expect(() => repo.importData(doc)).toThrow(error === 'too_new' ? /newer version/ : /^(?!.*newer version)/);
    expect(repo.listPlants()).toEqual([]);
  });
});

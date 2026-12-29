import { beforeEach, describe, expect, it } from 'vitest';
import type { Database } from '@sqlite.org/sqlite-wasm';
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

  it('keeps everything that was logged when the plant is of another species after all', () => {
    const other = '01a27998-d2ba-76e8-a28f-e7d152df59bb';
    const plant = repo.addPlant({ speciesId: SPECIES, nickname: 'Fikkie', location: 'Keuken' });
    repo.setLook(plant, { ...repo.getPlant(plant)!.look, potColour: 'blue', drawing: 'Hedera helix' });
    repo.logCare(plant, 'watered', '2025-02-01T09:00:00+01:00');
    repo.logCare(plant, 'watered', '2026-01-30T09:00:00+01:00');
    repo.setReminder(plant, 'water', 7);
    repo.setReminder(plant, 'repot', 365);
    const [before, log, repot] = [repo.getPlant(plant)!, repo.listCareEvents(plant), repo.listReminders(plant).find((r) => r.kind === 'repot')];

    repo.setSpecies(plant, { speciesId: other, drawing: null, intervals: { water: 4, repot: 365 } });
    expect(repo.getPlant(plant)).toEqual({ ...before, speciesId: other, look: { ...before.look, drawing: null }, rhythmSince: NOW().toISOString() });
    expect(repo.listCareEvents(plant)).toEqual(log);
    expect(repo.listReminders(plant)).toContainEqual(repot);
    expect(repo.listReminders(plant)).toContainEqual(expect.objectContaining({ kind: 'water', intervalDays: 4, nextDueAt: '2026-02-03' }));

    repo.setSpecies(plant, { speciesId: SPECIES, drawing: 'Hedera helix', rhythmSince: before.rhythmSince, intervals: { water: 7, repot: 365 } });
    expect(repo.getPlant(plant)).toEqual(before);
    expect(repo.listReminders(plant)).toContainEqual(expect.objectContaining({ kind: 'water', intervalDays: 7, nextDueAt: '2026-02-06' }));
    expect(() => repo.setSpecies(plant, { speciesId: 'monstera', drawing: null, intervals: {} })).toThrow();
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

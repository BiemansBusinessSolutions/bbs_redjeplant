import { beforeEach, describe, expect, it } from 'vitest';
import type { Database } from '@sqlite.org/sqlite-wasm';
import { UserRepo } from '../src/lib/userdb/repo.ts';
import { openMemoryUserDb } from './helpers/userdb.ts';

const v7 = /^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const SPECIES = '01a27998-d2ba-76e8-a28f-e7d152df59ba';

const allHlcs = (db: Database) =>
  db.selectValues('SELECT hlc FROM plant UNION ALL SELECT hlc FROM care_event') as string[];

let db: Database;
let repo: UserRepo;
beforeEach(async () => {
  db = await openMemoryUserDb();
  repo = UserRepo.open(db);
});

describe('plants', () => {
  it('adds a plant', () => {
    const id = repo.addPlant({ speciesId: SPECIES });
    expect(id).toMatch(v7);
    const plants = repo.listPlants();
    expect(plants).toHaveLength(1);
    expect(plants[0]).toMatchObject({ id, speciesId: SPECIES, nickname: null, location: null, lastWateredAt: null });
    expect(plants[0]!.createdAt).toMatch(/^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{3}Z$/);
  });

  it('lists the newest plant first', () => {
    const a = repo.addPlant({ speciesId: SPECIES });
    const b = repo.addPlant({ speciesId: null });
    expect(repo.listPlants().map((p) => p.id)).toEqual([b, a]);
  });

  it('trims the nickname and stores an empty location as null', () => {
    const id = repo.addPlant({ speciesId: SPECIES, location: 'Keuken' });
    repo.updatePlant(id, { nickname: '  Fikkie  ', location: '' });
    expect(repo.getPlant(id)).toMatchObject({ nickname: 'Fikkie', location: null });
  });

  const LOOK = { potColour: 'green', potShape: 'belly', potDecoration: 'face', potDiameterCm: 12, heightCm: 45, drawing: 'Ficus lyrata', light: 'shade' as const };
  const NO_LOOK = { potColour: null, potShape: null, potDecoration: null, potDiameterCm: null, heightCm: null, drawing: null, light: null };

  it('has no look until someone chooses one', () => {
    const id = repo.addPlant({ speciesId: SPECIES });
    expect(repo.getPlant(id)!.look).toEqual(NO_LOOK);
    repo.setLook(id, LOOK);
    expect(repo.getPlant(id)).toMatchObject({ look: LOOK, speciesId: SPECIES });
    repo.setLook(id, NO_LOOK);
    expect(repo.listPlants()[0]!.look).toEqual(NO_LOOK);
  });

  it.each([{ heightCm: 0 }, { heightCm: 1001 }, { potDiameterCm: 201 }, { potColour: '#fff"/>' }, { potShape: '' }])('refuses the look %j', (patch) => {
    const id = repo.addPlant({ speciesId: SPECIES });
    expect(() => repo.setLook(id, { ...LOOK, ...patch })).toThrow();
    expect(repo.getPlant(id)!.look).toEqual(NO_LOOK);
  });

  it('keeps the look in a backup', async () => {
    const id = repo.addPlant({ speciesId: SPECIES });
    repo.setLook(id, LOOK);
    const other = UserRepo.open(await openMemoryUserDb());
    other.importData(JSON.parse(JSON.stringify(repo.exportData())));
    expect(other.getPlant(id)!.look).toEqual(LOOK);
  });

  it('tombstones a plant and its care events', () => {
    const id = repo.addPlant({ speciesId: SPECIES });
    repo.logCare(id, 'watered', '2026-01-30T00:30:00+01:00');
    repo.deletePlant(id);
    expect(repo.listPlants()).toEqual([]);
    expect(repo.getPlant(id)).toBeUndefined();
    expect(db.selectValue('SELECT count(*) FROM care_event WHERE deleted_at IS NULL')).toBe(0);
    expect(db.selectValue('SELECT count(*) FROM care_event WHERE deleted_at IS NOT NULL')).toBe(1);
    expect(db.selectValue('SELECT count(*) FROM plant WHERE deleted_at IS NOT NULL')).toBe(1);
  });
});

describe('care events', () => {
  it('keeps the local offset as written', () => {
    const id = repo.addPlant({ speciesId: SPECIES });
    repo.logCare(id, 'watered', '2026-01-30T00:30:00+01:00');
    expect(repo.listCareEvents(id)).toEqual([
      expect.objectContaining({ plantId: id, type: 'watered', occurredAt: '2026-01-30T00:30:00+01:00', note: null })
    ]);
    expect(repo.listPlants()[0]!.lastWateredAt).toBe('2026-01-30T00:30:00+01:00');
  });

  it('keeps a summer offset as written', () => {
    const id = repo.addPlant({ speciesId: SPECIES });
    repo.logCare(id, 'watered', '2026-07-02T00:15:00+02:00');
    expect(repo.listCareEvents(id)[0]!.occurredAt).toBe('2026-07-02T00:15:00+02:00');
  });

  it('only counts watering for lastWateredAt', () => {
    const id = repo.addPlant({ speciesId: SPECIES });
    repo.logCare(id, 'watered', '2026-01-30T00:30:00+01:00');
    repo.logCare(id, 'fertilised', '2026-02-01T09:00:00+01:00');
    expect(repo.getPlant(id)!.lastWateredAt).toBe('2026-01-30T00:30:00+01:00');
    expect(repo.getPlant(id)!.lastFertilisedAt).toBe('2026-02-01T09:00:00+01:00');
    expect(repo.getPlant(id)!.lastRepottedAt).toBeNull();
  });

  it('lists the newest event first', () => {
    const id = repo.addPlant({ speciesId: SPECIES });
    repo.logCare(id, 'watered', '2026-01-30T00:30:00+01:00');
    repo.logCare(id, 'pruned', '2026-02-01T09:00:00+01:00', 'kort');
    expect(repo.listCareEvents(id).map((e) => [e.type, e.note])).toEqual([['pruned', 'kort'], ['watered', null]]);
  });

  it('deleting an event restores the previous lastWateredAt', () => {
    const id = repo.addPlant({ speciesId: SPECIES });
    repo.logCare(id, 'watered', '2026-01-30T00:30:00+01:00');
    const later = repo.logCare(id, 'watered', '2026-02-03T08:00:00+01:00');
    expect(repo.getPlant(id)!.lastWateredAt).toBe('2026-02-03T08:00:00+01:00');
    repo.deleteCareEvent(later);
    expect(repo.listCareEvents(id)).toHaveLength(1);
    expect(repo.getPlant(id)!.lastWateredAt).toBe('2026-01-30T00:30:00+01:00');
  });

  it('restoring a deleted event brings it back with its lastWateredAt', () => {
    const id = repo.addPlant({ speciesId: SPECIES });
    repo.logCare(id, 'watered', '2026-01-30T00:30:00+01:00');
    const later = repo.logCare(id, 'watered', '2026-02-03T08:00:00+01:00');
    repo.deleteCareEvent(later);
    repo.restoreCareEvent(later);
    expect(repo.listCareEvents(id).map((e) => e.id)).toContain(later);
    expect(repo.getPlant(id)!.lastWateredAt).toBe('2026-02-03T08:00:00+01:00');
  });

  it('refuses to restore an event of a deleted plant', () => {
    const id = repo.addPlant({ speciesId: SPECIES });
    const ev = repo.logCare(id, 'watered', '2026-01-30T00:30:00+01:00');
    repo.deletePlant(id);
    expect(() => repo.restoreCareEvent(ev)).toThrow();
    expect(db.selectValue('SELECT count(*) FROM care_event WHERE deleted_at IS NULL')).toBe(0);
  });

  it('refuses care for a deleted or unknown plant', () => {
    const id = repo.addPlant({ speciesId: SPECIES });
    repo.deletePlant(id);
    expect(() => repo.logCare(id, 'watered', '2026-01-30T00:30:00+01:00')).toThrow();
    expect(() => repo.logCare('01a27998-d2ba-76e8-a28f-000000000000', 'watered', '2026-01-30T00:30:00+01:00')).toThrow();
  });
});

describe('clock and device', () => {
  it('gives every write a larger hlc', () => {
    const id = repo.addPlant({ speciesId: SPECIES });
    repo.logCare(id, 'watered', '2026-01-30T00:30:00+01:00');
    repo.updatePlant(id, { nickname: 'Fikkie' });
    const ev = repo.logCare(id, 'moved', '2026-01-31T10:00:00+01:00');
    const hlcAfterLog = db.selectValue('SELECT hlc FROM care_event WHERE id = ?', [ev]) as string;
    const plantHlcBefore = db.selectValue('SELECT hlc FROM plant WHERE id = ?', [id]) as string;
    expect(hlcAfterLog > plantHlcBefore).toBe(true);
    repo.deleteCareEvent(ev);
    expect((db.selectValue('SELECT hlc FROM care_event WHERE id = ?', [ev]) as string) > hlcAfterLog).toBe(true);
    const hlcAfterDelete = db.selectValue('SELECT hlc FROM care_event WHERE id = ?', [ev]) as string;
    repo.restoreCareEvent(ev);
    expect((db.selectValue('SELECT hlc FROM care_event WHERE id = ?', [ev]) as string) > hlcAfterDelete).toBe(true);
  });

  it('keeps the device id and continues the clock after reopening', () => {
    const fixed = () => new Date('2026-12-15T10:33:00Z');
    const first = UserRepo.open(db, fixed);
    const id = first.addPlant({ speciesId: SPECIES });
    first.logCare(id, 'watered', '2026-01-30T00:30:00+01:00');
    const device = db.selectValue("SELECT value FROM setting WHERE key = 'device_id'");
    expect(device).toMatch(v7);
    // Reopened in the same millisecond, then with the clock set back an hour.
    for (const now of [fixed, () => new Date('2026-12-15T09:33:00Z')]) {
      const before = allHlcs(db);
      const again = UserRepo.open(db, now);
      expect(db.selectValue("SELECT value FROM setting WHERE key = 'device_id'")).toBe(device);
      again.logCare(id, 'note', '2026-01-30T01:00:00+01:00');
      const newest = db.selectValue('SELECT max(hlc) FROM care_event') as string;
      for (const h of before) expect(newest > h).toBe(true);
    }
  });
});

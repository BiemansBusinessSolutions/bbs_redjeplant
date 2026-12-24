import { beforeEach, describe, expect, it } from 'vitest';
import type { Database } from '@sqlite.org/sqlite-wasm';
import type { Outcome } from '../src/lib/check/history.ts';
import { UserRepo, type CheckRecord } from '../src/lib/userdb/repo.ts';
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

const picture = (fill: number, size = 40_000) => ({ jpeg: new Uint8Array(size).fill(fill).with(0, 0xff).with(1, 0xd8).with(2, 0xff), width: 768, height: 1024 });
const pictures = (of: Database) => of.selectValue('SELECT count(*) FROM photo_file');

describe('the checks of a plant', () => {
  const check: CheckRecord = { symptom: 'yellow_leaves', answers: [['soil', 'wet'], ['pest', 'none']], result: 'one', causes: ['too_wet'], occurredAt: '2026-06-01T23:30:00+02:00' };
  let id: string;
  beforeEach(() => (id = repo.addPlant({ speciesId: SPECIES })));

  it('are kept, newest first, for one plant or for all', () => {
    const other = repo.addPlant({ speciesId: SPECIES });
    const first = repo.saveCheck(id, check);
    const second = repo.saveCheck(id, { ...check, symptom: 'spots', result: 'nothing_left', causes: [], occurredAt: '2026-06-15T10:00:00+02:00' });
    repo.saveCheck(other, check);
    expect(repo.listChecks(id).map((c) => c.id)).toEqual([second, first]);
    expect(repo.listChecks(id)[1]).toEqual({
      id: first, plantId: id, symptom: 'yellow_leaves', answers: check.answers, result: 'one', causes: ['too_wet'], occurred_at: check.occurredAt, outcome: null
    });
    expect(repo.listChecks()).toHaveLength(3);
  });

  it('are replaced by another one for the same symptom on the same day, until the outcome is known', () => {
    const first = repo.saveCheck(id, check);
    expect(repo.saveCheck(id, { ...check, result: 'two', causes: ['too_dry', 'dry_air'], occurredAt: '2026-06-01T23:40:00+02:00' })).toBe(first);
    expect(repo.listChecks(id)).toMatchObject([{ result: 'two', causes: ['too_dry', 'dry_air'], occurred_at: '2026-06-01T23:40:00+02:00' }]);
    expect(repo.saveCheck(id, { ...check, symptom: 'spots' })).not.toBe(first);
    repo.setOutcome(first, 'same');
    expect(repo.saveCheck(id, check)).not.toBe(first);
    expect(repo.listChecks(id)).toHaveLength(3);
  });

  it('keep what the user said about them later', () => {
    const kept = repo.saveCheck(id, check);
    repo.setOutcome(kept, 'better');
    expect(repo.listChecks(id)[0]!.outcome).toBe('better');
    repo.setOutcome(kept, null);
    expect(repo.listChecks(id)[0]!.outcome).toBeNull();
    expect(() => repo.setOutcome(kept, 'worse' as Outcome)).toThrow();
  });

  it('can be deleted and brought back, and go with their plant', () => {
    const kept = repo.saveCheck(id, check);
    repo.deleteCheck(kept);
    expect(repo.listChecks(id)).toEqual([]);
    repo.restoreCheck(kept);
    expect(repo.listChecks(id)).toHaveLength(1);
    repo.deletePlant(id);
    repo.restoreCheck(kept);
    expect(repo.listChecks()).toEqual([]);
    expect(() => repo.saveCheck(id, check)).toThrow();
  });
});

describe('the photo of a plant', () => {
  let id: string;
  beforeEach(() => (id = repo.addPlant({ speciesId: SPECIES })));

  it('is stored and shown in a frame', () => {
    expect(repo.getPlant(id)!.photoId).toBeNull();
    const photo = repo.setPhoto(id, picture(1));
    expect(repo.listPlants()[0]).toMatchObject({ photoId: photo, look: { shownAs: 'framed' } });
    expect(repo.getPhoto(photo)).toEqual(picture(1));
  });

  it('replaces the one before it', () => {
    const first = repo.setPhoto(id, picture(1));
    const second = repo.setPhoto(id, picture(2));
    expect(repo.getPlant(id)!.photoId).toBe(second);
    expect(repo.getPhoto(first)).toBeUndefined();
    expect(pictures(db)).toBe(1);
  });

  it('is gone after deleting it, and the drawing is back', () => {
    repo.setPhoto(id, picture(1));
    repo.removePhoto(id);
    expect(repo.getPlant(id)).toMatchObject({ photoId: null, look: { shownAs: null } });
    expect(pictures(db)).toBe(0);
  });

  it('is deleted with its plant', () => {
    repo.setPhoto(id, picture(1));
    repo.deletePlant(id);
    expect(pictures(db)).toBe(0);
    expect(db.selectValue('SELECT count(*) FROM photo WHERE deleted_at IS NULL')).toBe(0);
  });

  it('is refused when it is no JPEG, too large, or of a plant that is gone', () => {
    repo.setPhoto(id, picture(1));
    const before = repo.getPlant(id);
    expect(() => repo.setPhoto(id, { ...picture(1), jpeg: new Uint8Array(100) })).toThrow();
    expect(() => repo.setPhoto(id, picture(1, 2 * 1024 * 1024 + 1))).toThrow();
    expect(repo.getPlant(id)).toEqual(before);
    repo.deletePlant(id);
    expect(() => repo.setPhoto(id, picture(1))).toThrow();
  });

  it('can be cut out, and keeps that in a backup', async () => {
    const photo = repo.setPhoto(id, picture(1));
    const cutout = new Uint8Array(8192).fill(0x0f);
    repo.setCutout(id, photo, cutout);
    expect(repo.getPlant(id)!.look.shownAs).toBe('cutout');
    expect(repo.getPhoto(photo)).toEqual({ ...picture(1), cutout });
    const other = UserRepo.open(await openMemoryUserDb());
    other.importData(JSON.parse(JSON.stringify(repo.exportData())));
    expect(other.getPhoto(photo)).toEqual({ ...picture(1), cutout });

    expect(() => repo.setCutout(id, photo, new Uint8Array(100))).toThrow();
    // Undoing a deletion stores the picture again, cut out as it was.
    const kept = repo.getPhoto(photo)!;
    repo.removePhoto(id);
    expect(() => repo.setCutout(id, photo, cutout)).toThrow();
    expect(repo.getPlant(id)!.look.shownAs).toBeNull();
    expect(repo.getPhoto(repo.setPhoto(id, kept))).toEqual(kept);
    expect(repo.getPlant(id)!.look.shownAs).toBe('cutout');
  });

  it('comes back from a backup, and a newer deletion wins', async () => {
    const photo = repo.setPhoto(id, picture(7));
    const backup = JSON.parse(JSON.stringify(repo.exportData()));
    const otherDb = await openMemoryUserDb();
    const other = UserRepo.open(otherDb);
    other.importData(backup);
    expect(other.getPlant(id)).toMatchObject({ photoId: photo, look: { shownAs: 'framed' } });
    expect(other.getPhoto(photo)).toEqual(picture(7));
    repo.removePhoto(id);
    other.importData(JSON.parse(JSON.stringify(repo.exportData())));
    expect(other.getPlant(id)!.photoId).toBeNull();
    expect(pictures(otherDb)).toBe(0);
    // The old backup does not bring it back.
    repo.importData(backup);
    expect(repo.getPlant(id)!.photoId).toBeNull();
    expect(pictures(db)).toBe(0);
  });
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

  const LOOK = { potColour: 'green', potShape: 'belly', potDecoration: 'heart', potDecorationColour: 'yellow', potDiameterCm: 12, heightCm: 45, drawing: 'Ficus lyrata', light: 'shade' as const, shownAs: null };
  const NO_LOOK = { potColour: null, potShape: null, potDecoration: null, potDecorationColour: null, potDiameterCm: null, heightCm: null, drawing: null, light: null, shownAs: null };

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

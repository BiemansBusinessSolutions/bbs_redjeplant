import { bytesToHex } from '@noble/hashes/utils.js';
import type { Database } from '@sqlite.org/sqlite-wasm';
import { beforeEach, describe, expect, it } from 'vitest';
import { SyncApi } from '../src/lib/sync/api.ts';
import { GardenKeys } from '../src/lib/sync/crypto.ts';
import { syncRound, type SyncDb } from '../src/lib/sync/engine.ts';
import { UserRepo } from '../src/lib/userdb/repo.ts';
import { FakeServer } from './helpers/sync-server.ts';
import { openMemoryUserDb } from './helpers/userdb.ts';

const SPECIES = '01a27998-d2ba-76e8-a28f-e7d152df59ba';
const keys = new GardenKeys(new Uint8Array(32).fill(7));
const jpeg = (n: number) => Uint8Array.of(0xff, 0xd8, 0xff, n, n, n);
let now = Date.UTC(2026, 1, 1, 12);
let server: FakeServer;

class Device implements SyncDb {
  readonly api = new SyncApi(keys.token, (...args) => server.fetch(...args), 'https://test');
  readonly db: Database;
  readonly repo: UserRepo;
  constructor(db: Database, /** How far its clock is off. */ skew = 0) {
    this.db = db;
    this.repo = UserRepo.open(db, () => new Date(now + skew));
  }
  static make = async (skew = 0) => new Device(await openMemoryUserDb(), skew);
  // As through the worker: arguments and results are copies.
  call: SyncDb['call'] = async (method, ...args) =>
    structuredClone((this.repo[method] as (...a: unknown[]) => unknown).apply(this.repo, structuredClone(args))) as never;
  sync = () => syncRound(this, this.api, keys);
  /** All that is synced, as text. */
  content = () => {
    const { exported_at: _, ...rest } = this.repo.exportData();
    return JSON.stringify(rest, null, 1);
  };
  value = (sql: string) => this.db.selectValue(sql);
}

let a: Device;
let b: Device;
beforeEach(async () => {
  server = new FakeServer();
  [a, b] = [await Device.make(), await Device.make()];
  await a.api.create();
  server.of(keys.token).state = 'active';
});

describe('a round of sync', () => {
  it('brings plants, their log and their photo to another device', async () => {
    const plant = a.repo.addPlant({ speciesId: SPECIES, nickname: 'Fien' });
    a.repo.logCare(plant, 'watered', '2026-01-30T08:00:00+01:00');
    a.repo.setReminder(plant, 'water', 7);
    const photo = a.repo.setPhoto(plant, { jpeg: jpeg(1), width: 10, height: 20, cutout: new Uint8Array(8192).fill(3) });
    await a.sync();
    await b.sync();
    expect(b.content()).toBe(a.content());
    expect(b.repo.getPhoto(photo)!.jpeg).toEqual(jpeg(1));
    expect(b.repo.listReminders()).toMatchObject([{ nextDueAt: '2026-02-06' }]);
  });

  it('shows the server nothing that can be read', async () => {
    const plant = a.repo.addPlant({ speciesId: SPECIES, nickname: 'Fien' });
    await a.sync();
    const { records } = server.of(keys.token);
    const [name, record] = [...records][0]!;
    expect(name).not.toContain(plant.replaceAll('-', ''));
    expect(atob(record.data)).not.toMatch(/Fien|plant/);
    // Padded, so its length tells little.
    expect((atob(record.data).length - 41) % 256).toBe(0);
  });

  it('does nothing when nothing changed', async () => {
    a.repo.addPlant({ speciesId: SPECIES });
    await a.sync();
    server.log.length = 0;
    await a.sync();
    expect(server.log).toEqual(['GET garden', 'GET records']);
  });

  it('pulls first when another device was ahead', async () => {
    const plant = a.repo.addPlant({ speciesId: SPECIES, nickname: 'Een' });
    await a.sync();
    await b.sync();
    // While A is about to push, B gets its change in.
    a.repo.updatePlant(plant, { nickname: 'Van A' });
    now += 1000;
    b.repo.updatePlant(plant, { nickname: 'Van B' });
    server.before = async (request) => {
      if (request !== 'POST records') return;
      server.before = undefined;
      await b.sync();
    };
    await a.sync();
    expect(a.repo.getPlant(plant)!.nickname).toBe('Van B');
    expect(a.repo.syncPending(10)).toEqual([]);
  });

  it('keeps a change that is made while a round runs', async () => {
    const plant = a.repo.addPlant({ speciesId: SPECIES, nickname: 'Een' });
    server.before = (request) => {
      if (request !== 'POST records') return;
      server.before = undefined;
      a.repo.updatePlant(plant, { nickname: 'Twee' });
    };
    await a.sync();
    await b.sync();
    expect(b.repo.getPlant(plant)!.nickname).toBe('Twee');
  });

  it('goes on after an answer that never arrived', async () => {
    const plant = a.repo.addPlant({ speciesId: SPECIES, nickname: 'Een' });
    a.repo.setPhoto(plant, { jpeg: jpeg(1), width: 1, height: 1 });
    server.dropAnswerTo = 'POST records';
    await expect(a.sync()).rejects.toMatchObject({ code: 'offline' });
    await a.sync();
    await b.sync();
    expect(b.content()).toBe(a.content());
    expect([...server.of(keys.token).records.values()].every((r) => r.version === 1)).toBe(true);
  });

  it('only reads without a subscription, and pushes once there is one', async () => {
    a.repo.addPlant({ speciesId: SPECIES });
    await a.sync();
    server.of(keys.token).state = 'lapsed';
    b.repo.addPlant({ speciesId: SPECIES });
    expect((await b.sync()).subscription.state).toBe('lapsed');
    expect(b.repo.listPlants()).toHaveLength(2);
    expect(b.repo.syncPending(10)).toHaveLength(1);
    server.of(keys.token).state = 'active';
    await b.sync();
    await a.sync();
    expect(a.repo.listPlants()).toHaveLength(2);
  });

  it('fills a garden that was deleted and made again', async () => {
    const plant = a.repo.addPlant({ speciesId: SPECIES, nickname: 'Fien' });
    a.repo.setPhoto(plant, { jpeg: jpeg(1), width: 1, height: 1 });
    await a.sync();
    server.gardens.clear();
    await expect(a.sync()).rejects.toMatchObject({ code: 'unknown_garden' });
    await a.api.create();
    server.of(keys.token).state = 'active';
    await a.sync();
    await b.sync();
    expect(b.content()).toBe(a.content());
    expect(b.repo.listPlants()[0]!.photoId).not.toBeNull();
  });

  it('starts over when the server went back to a backup', async () => {
    const g = server.of(keys.token);
    a.repo.addPlant({ speciesId: SPECIES });
    await a.sync();
    const backup = { seq: g.seq, records: new Map(g.records) };
    a.repo.addPlant({ speciesId: SPECIES });
    await a.sync();
    // The one who puts the backup back gives every garden a new epoch.
    Object.assign(g, backup, { epoch: 'new' });
    await a.sync();
    await b.sync();
    expect(b.repo.listPlants()).toHaveLength(2);
  });

  it('removes the picture of a deleted photo everywhere', async () => {
    const plant = a.repo.addPlant({ speciesId: SPECIES });
    a.repo.setPhoto(plant, { jpeg: jpeg(1), width: 1, height: 1 });
    await a.sync();
    await b.sync();
    b.repo.removePhoto(plant);
    await b.sync();
    await a.sync();
    expect(server.of(keys.token).photos.size).toBe(0);
    expect(a.value('SELECT count(*) FROM photo_file')).toBe(0);
    expect(a.repo.getPlant(plant)).toMatchObject({ photoId: null, look: { shownAs: null } });
  });

  it('leaves a photo without its picture out of sight and out of a backup, until it arrives', async () => {
    const plant = a.repo.addPlant({ speciesId: SPECIES });
    const photo = a.repo.setPhoto(plant, { jpeg: jpeg(1), width: 1, height: 1 });
    await a.sync();
    server.before = (request) => {
      if (request.startsWith('GET photos/')) throw new TypeError('connection lost');
    };
    await expect(b.sync()).rejects.toMatchObject({ code: 'offline' });
    expect(b.repo.getPlant(plant)!.photoId).toBeNull();
    expect(b.repo.exportData().photo).toEqual([]);
    server.before = undefined;
    await b.sync();
    expect(b.repo.getPlant(plant)!.photoId).toBe(photo);
  });

  it('refuses a record that the server changed or moved', async () => {
    a.repo.addPlant({ speciesId: SPECIES });
    a.repo.addPlant({ speciesId: SPECIES });
    await a.sync();
    const [x, y] = [...server.of(keys.token).records.values()] as unknown as [{ data: string }, { data: string }];
    [x.data, y.data] = [y.data, x.data];
    await expect(b.sync()).rejects.toThrow();
    expect(b.repo.listPlants()).toEqual([]);
  });

  it('gets a row of a newer app right after an update', async () => {
    const plant = a.repo.addPlant({ speciesId: SPECIES });
    await a.sync();
    await b.sync();
    // Held as if B could not read it; the next app version can.
    a.repo.updatePlant(plant, { nickname: 'Nieuw' });
    const [row] = a.repo.syncPending(1);
    b.db.exec({ sql: 'INSERT INTO sync_held (name, version, record) VALUES (?, 2, ?)', bind: [bytesToHex(keys.recordName(plant)), row!.json] });
    expect(b.repo.syncSettle()).toBe(true);
    expect(b.repo.getPlant(plant)!.nickname).toBe('Nieuw');
    expect(b.value('SELECT count(*) FROM sync_held')).toBe(0);
  });
});

it('ends with the same plants on every device, whatever they did and in whatever order they synced', async () => {
  // A small random generator with a seed, so that a failure can be repeated.
  for (let seed = 1; seed <= 25; seed++) {
    server = new FakeServer();
    let s = seed * 7919;
    const random = (n: number) => ((s = (s * 48271) % 2147483647), s % n);
    // One clock is a day behind, one an hour ahead.
    const devices = [await Device.make(), await Device.make(-86_400_000), await Device.make(3_600_000)];
    await devices[0]!.api.create();
    server.of(keys.token).state = 'active';
    for (let step = 0; step < 60; step++) {
      now += random(5) * 60_000;
      const d = devices[random(3)]!;
      const plants = d.repo.listPlants();
      const plant = plants[random(Math.max(1, plants.length))]?.id;
      const act = random(12);
      if (!plant || act === 0) d.repo.addPlant({ speciesId: SPECIES });
      else if (act === 1) d.repo.updatePlant(plant, { nickname: `naam ${step}` });
      else if (act === 2) d.repo.deletePlant(plant);
      else if (act === 3) d.repo.setReminder(plant, 'water', 1 + random(9));
      else if (act === 4) d.repo.deleteReminder(plant, 'water');
      else if (act === 5) d.repo.setPhoto(plant, { jpeg: jpeg(step), width: 1, height: 1 });
      else if (act === 6) d.repo.removePhoto(plant);
      else if (act <= 8) d.repo.logCare(plant, random(4) ? 'watered' : 'soil_wet', new Date(now).toISOString());
      else if (act === 9) {
        const event = d.repo.listCareEvents(plant)[0];
        if (event) d.repo.deleteCareEvent(event.id);
      } else {
        if (random(4) === 0) server.dropAnswerTo = 'POST records';
        await d.sync().catch(() => {});
      }
    }
    server.dropAnswerTo = undefined;
    // They settle, and then they stay quiet.
    for (let i = 0; i < 3; i++) for (const d of devices) await d.sync();
    const contents = devices.map((d) => d.content());
    expect(contents[1], `seed ${seed}`).toBe(contents[0]);
    expect(contents[2], `seed ${seed}`).toBe(contents[0]);
    server.log.length = 0;
    for (const d of devices) await d.sync();
    expect(server.log.filter((r) => r.startsWith('POST')), `seed ${seed}`).toEqual([]);
    const repo = devices[0]!;
    expect(repo.value('SELECT count(*) FROM (SELECT 1 FROM reminder WHERE deleted_at IS NULL GROUP BY plant_id, kind HAVING count(*) > 1)')).toBe(0);
    expect(repo.value('SELECT count(*) FROM photo f WHERE f.deleted_at IS NULL AND NOT EXISTS (SELECT 1 FROM photo_file x WHERE x.photo_id = f.id)')).toBe(0);
    expect(server.of(keys.token).photos.size).toBe(repo.value('SELECT count(*) FROM photo_file'));
  }
}, 120_000);

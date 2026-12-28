import type { Database } from '@sqlite.org/sqlite-wasm';
import { sha256 } from '@noble/hashes/sha2.js';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { codeLink, readCode } from '../src/lib/sync/code.ts';
import { SyncState } from '../src/lib/sync/state.svelte.ts';
import { UserRepo } from '../src/lib/userdb/repo.ts';
import { SyncApi } from '../src/lib/sync/api.ts';
import { deviceName } from '../src/lib/sync/device.ts';
import { newPair, openCode, pairId, waitForCode } from '../src/lib/sync/pair.ts';
import { FakeServer } from './helpers/sync-server.ts';
import { openMemoryUserDb } from './helpers/userdb.ts';

// Argon2id is slow on purpose; sync-crypto.test.ts tests it.
vi.mock(import('../src/lib/sync/crypto.ts'), async (original) => ({ ...(await original()), deriveRoot: (entropy: Uint8Array) => Promise.resolve(sha256(entropy)) }));

let server: FakeServer;

async function device(db?: Database, name = 'Test') {
  const repo = UserRepo.open(db ?? (await openMemoryUserDb()), () => new Date());
  const call = async (method: keyof UserRepo, ...args: unknown[]) => structuredClone((repo[method] as (...a: unknown[]) => unknown).apply(repo, structuredClone(args)));
  const sync = new SyncState({ call: call as never }, (...args) => server.fetch(...args), name);
  await sync.load();
  return { repo, sync };
}
type Device = Awaited<ReturnType<typeof device>>;
const names = (d: Device) => d.repo.listPlants().map((p) => p.nickname).sort();

let a: Device;
beforeEach(async () => {
  server = new FakeServer();
  a = await device();
});

/** A garden with a subscription, as after paying. */
async function started(d: Device): Promise<void> {
  await d.sync.start();
  await d.sync.keep();
  server.of(d.sync.token!).state = 'active';
  await d.sync.sync();
}

describe('sync on a device', () => {
  it('is off, and asks the server nothing', async () => {
    await a.sync.sync();
    expect(a.sync.status).toBe('off');
    expect(server.log).toEqual([]);
  });

  it('brings the plants to a new device with the code alone', async () => {
    a.repo.addPlant({ speciesId: null, nickname: 'Fien' });
    await started(a);
    const b = await device();
    b.repo.addPlant({ speciesId: null, nickname: 'Bert' });
    const read = readCode(codeLink(a.sync.entropy!));
    if (!read.ok) throw new Error(read.why);
    expect((await b.sync.find(read.entropy)).records).toBe(1);
    await b.sync.join(read.entropy);
    await a.sync.sync();
    expect(names(a)).toEqual(['Bert', 'Fien']);
    expect(names(b)).toEqual(['Bert', 'Fien']);
    expect(b.sync).toMatchObject({ status: 'on', kept: true, problem: undefined });
  });

  it('is still on after the app closed', async () => {
    const db = await openMemoryUserDb();
    const first = await device(db);
    await first.sync.start();
    const again = await device(db);
    expect(again.sync).toMatchObject({ status: 'on', kept: false, token: first.sync.token });
    expect(again.sync.entropy).toEqual(first.sync.entropy);
  });

  it('says when there is no garden with a code', async () => {
    await expect(a.sync.find(new Uint8Array(14))).rejects.toMatchObject({ code: 'unknown_garden' });
    await expect(a.sync.join(new Uint8Array(14))).rejects.toMatchObject({ code: 'unknown_garden' });
    expect(a.sync.status).toBe('off');
  });

  it('moves everything and the subscription to a new code', async () => {
    a.repo.addPlant({ speciesId: null, nickname: 'Fien' });
    await started(a);
    const old = { token: a.sync.token!, entropy: a.sync.entropy! };
    const b = await device();
    await b.sync.join(old.entropy);
    await a.sync.replace();
    expect(a.sync).toMatchObject({ problem: undefined, kept: false });
    expect(server.of(old.token)).toBeUndefined();
    expect(server.of(a.sync.token!)).toMatchObject({ state: 'active' });
    expect(server.of(a.sync.token!).records.size).toBe(1);
    // The other device keeps its plants, and goes on with the new code.
    await b.sync.sync();
    expect(b.sync.attention).toBe('gone');
    expect(names(b)).toEqual(['Fien']);
    await b.sync.join(a.sync.entropy!);
    expect(b.sync.attention).toBeUndefined();
    expect(names(b)).toEqual(['Fien']);
  });

  it.each(['POST garden/take-over', 'POST records', 'DELETE garden'])('finishes the move later when the answer to %s gets lost', async (request) => {
    a.repo.addPlant({ speciesId: null, nickname: 'Fien' });
    await started(a);
    const old = a.sync.token!;
    server.dropAnswerTo = request;
    await a.sync.replace();
    expect(a.sync.problem).toBe('offline');
    await a.sync.sync();
    expect(a.sync.problem).toBeUndefined();
    expect(server.of(old)).toBeUndefined();
    expect(server.of(a.sync.token!).records.size).toBe(1);
    expect(a.repo.syncSettings().sync_old).toBeUndefined();
  });

  it('does not replace the code while there is no connection', async () => {
    await started(a);
    const before = a.sync.token;
    server.offline = true;
    await expect(a.sync.replace()).rejects.toMatchObject({ code: 'offline' });
    expect(a.sync.token).toBe(before);
  });

  it('stops on this device only, and leaves the plants', async () => {
    a.repo.addPlant({ speciesId: null, nickname: 'Fien' });
    await started(a);
    const token = a.sync.token!;
    await a.sync.stop();
    expect(a.sync).toMatchObject({ status: 'off', token: undefined, entropy: undefined });
    expect(a.repo.syncSettings()).toEqual({});
    expect(names(a)).toEqual(['Fien']);
    expect(server.of(token).records.size).toBe(1);
  });

  it('deletes the garden, but not while a subscription goes on', async () => {
    await started(a);
    const token = a.sync.token!;
    server.of(token).renews = true;
    await expect(a.sync.delete()).rejects.toMatchObject({ code: 'subscription_renews' });
    expect(a.sync.status).toBe('on');
    server.of(token).renews = false;
    await a.sync.delete();
    expect(a.sync.status).toBe('off');
    expect(server.of(token)).toBeUndefined();
  });

  it('runs once more when something changed during a round', async () => {
    await started(a);
    server.log.length = 0;
    const first = a.sync.sync();
    a.repo.addPlant({ speciesId: null, nickname: 'Later' });
    await Promise.all([first, a.sync.sync()]);
    expect(server.of(a.sync.token!).records.size).toBe(1);
    expect(server.log.filter((r) => r === 'GET garden')).toHaveLength(2);
  });
});

describe('the devices of a garden', () => {
  it('see each other, this one first', async () => {
    await started(a);
    const b = await device(undefined, 'Telefoon');
    await b.sync.join(a.sync.entropy!);
    await a.sync.sync();
    expect(a.sync.devices.map((d) => [d.id, d.name, d.app])).toEqual([[a.sync.device, 'Test', 'web'], [b.sync.device, 'Telefoon', 'web']]);
    expect(b.sync.devices.map((d) => d.name)).toEqual(['Telefoon', 'Test']);
    // The server cannot read it, and is told once a day.
    expect(atob(server.of(a.sync.token!).devices.get(b.sync.device!)!)).not.toContain('Telefoon');
    server.log.length = 0;
    await a.sync.sync();
    expect(server.log).toEqual(['GET garden', 'GET records']);
  });

  it('can be removed, and then forget the code but not the plants', async () => {
    a.repo.addPlant({ speciesId: null, nickname: 'Fien' });
    await started(a);
    const db = await openMemoryUserDb();
    const b = await device(db);
    const code = a.sync.entropy!;
    await b.sync.join(code);
    await a.sync.sync();
    const id = b.sync.device!;
    await a.sync.remove(id);
    expect(a.sync.devices.map((d) => d.id)).toEqual([a.sync.device]);
    await b.sync.sync();
    expect(b.sync).toMatchObject({ status: 'off', attention: 'removed', entropy: undefined, token: undefined });
    expect(b.repo.syncSettings()).toEqual({ sync_removed: '1' });
    expect(names(b)).toEqual(['Fien']);
    // It still says so after the app was closed, until somebody saw it.
    const again = await device(db);
    expect(again.sync.attention).toBe('removed');
    await again.sync.seen();
    expect(again.sync.attention).toBeUndefined();
    expect(again.repo.syncSettings()).toEqual({});
    // The others go on, and with the code it is a new device.
    await a.sync.sync();
    expect(a.sync.problem).toBeUndefined();
    await again.sync.join(code);
    expect(again.sync).toMatchObject({ status: 'on', problem: undefined });
    expect(again.sync.device).not.toBe(id);
  });

  it('lose the one that stops', async () => {
    await started(a);
    const b = await device();
    await b.sync.join(a.sync.entropy!);
    await b.sync.stop();
    await a.sync.sync();
    expect(a.sync.devices).toHaveLength(1);
  });

  it('keep their id with a new code', async () => {
    await started(a);
    const id = a.sync.device;
    await a.sync.replace();
    expect(a.sync.device).toBe(id);
    expect([...server.of(a.sync.token!).devices.keys()]).toEqual([id]);
  });

  it('get an id when sync was on before they had one', async () => {
    const db = await openMemoryUserDb();
    const first = await device(db);
    await started(first);
    first.repo.setSyncSettings({ sync_device: undefined });
    const again = await device(db);
    expect(again.sync.device).toMatch(/^[0-9a-f]{32}$/);
    expect(again.repo.syncSettings().sync_device).toBe(again.sync.device);
  });

  it('have a name that tells them apart', () => {
    const iphone = 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.5 Mobile/15E148 Safari/604.1';
    const mac = 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.5 Safari/605.1.15';
    const edge = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36 Edg/140.0.0.0';
    expect([deviceName(iphone, 5), deviceName(mac), deviceName(mac, 5), deviceName(edge), deviceName('?')]).toEqual(['iPhone, Safari', 'Mac, Safari', 'iPad, Safari', 'Windows, Edge', 'Browser']);
  });
});

describe('a new device that shows a QR code', () => {
  it('gets the code from the one that scans it', async () => {
    vi.useFakeTimers();
    try {
      const pair = newPair();
      const waiting = waitForCode(pair, new AbortController().signal, new SyncApi(undefined, (...args) => server.fetch(...args)));
      await a.sync.start();
      await vi.advanceTimersByTimeAsync(5000);
      await a.sync.answer(pair.public);
      await vi.advanceTimersByTimeAsync(5000);
      expect(await waiting).toEqual(a.sync.entropy);
      // Only the first answer counts.
      await expect(a.sync.answer(pair.public)).rejects.toMatchObject({ code: 'answered' });
      expect([...server.pairs.keys()]).toEqual([[...pairId(pair.public)].map((b) => b.toString(16).padStart(2, '0')).join('')]);
      expect(openCode(pair, Uint8Array.from(atob([...server.pairs.values()][0]!), (c) => c.charCodeAt(0)))).toEqual(a.sync.entropy);
    } finally {
      vi.useRealTimers();
    }
  });

  it('gives up after a while', async () => {
    vi.useFakeTimers();
    try {
      const waiting = waitForCode(newPair(), new AbortController().signal, new SyncApi(undefined, (...args) => server.fetch(...args)));
      server.offline = true;
      await vi.advanceTimersByTimeAsync(16 * 60_000);
      expect(await waiting).toBeUndefined();
    } finally {
      vi.useRealTimers();
    }
  });
});

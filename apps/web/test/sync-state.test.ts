import type { Database } from '@sqlite.org/sqlite-wasm';
import { sha256 } from '@noble/hashes/sha2.js';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { codeLink, readCode } from '../src/lib/sync/code.ts';
import { SyncState } from '../src/lib/sync/state.svelte.ts';
import { UserRepo } from '../src/lib/userdb/repo.ts';
import { FakeServer } from './helpers/sync-server.ts';
import { openMemoryUserDb } from './helpers/userdb.ts';

// Argon2id is slow on purpose; sync-crypto.test.ts tests it.
vi.mock(import('../src/lib/sync/crypto.ts'), async (original) => ({ ...(await original()), deriveRoot: (entropy: Uint8Array) => Promise.resolve(sha256(entropy)) }));

let server: FakeServer;

async function device(db?: Database) {
  const repo = UserRepo.open(db ?? (await openMemoryUserDb()), () => new Date());
  const call = async (method: keyof UserRepo, ...args: unknown[]) => structuredClone((repo[method] as (...a: unknown[]) => unknown).apply(repo, structuredClone(args)));
  const sync = new SyncState({ call: call as never }, (...args) => server.fetch(...args));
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

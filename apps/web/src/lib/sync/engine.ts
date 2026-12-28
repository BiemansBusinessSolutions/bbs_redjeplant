// One round of sync (shared/sync/SPEC.md §5): pull, merge, push, and get the pictures.
import { bytesToHex, hexToBytes } from '@noble/hashes/utils.js';
import { fromBase64, toBase64 } from '../userdb/base64.ts';
import type { RepoMethod } from '../userdb/protocol.ts';
import type { RepoArgs, RepoResult } from '../userdb/client.ts';
import type { PushedRecord } from '../userdb/sync-store.ts';
import { SyncError, type GardenInfo, type SyncApi } from './api.ts';
import type { GardenKeys } from './crypto.ts';

/** The user DB; in the app that is `userDb`. */
export interface SyncDb {
  call<M extends RepoMethod>(method: M, ...args: RepoArgs<M>): Promise<RepoResult<M>>;
}

const MAX_TRIES = 5;
/** The server takes 200 records and 4 MiB of data at once. */
const BATCH = 200;
const BATCH_BYTES = 3_500_000;

/**
 * Returns what the server said about the garden. Without an active subscription it only pulls. `greet` hears of the garden before
 * anything else happens.
 */
export async function syncRound(db: SyncDb, api: SyncApi, keys: GardenKeys, greet?: (garden: GardenInfo) => Promise<void>): Promise<GardenInfo> {
  for (let attempt = 1; ; attempt++) {
    const garden = await api.garden();
    if (attempt === 1) await greet?.(garden);
    const settings = await db.call('syncSettings');
    if (settings.sync_epoch !== undefined && (settings.sync_epoch !== garden.epoch || Number(settings.sync_since) > garden.seq)) await db.call('syncStartOver', {});
    try {
      await pull(db, api, keys, garden.epoch);
      const done = garden.subscription.state !== 'active' || (await push(db, api, keys, garden.epoch));
      if (done) {
        await getPictures(db, api, keys);
        return garden;
      }
    } catch (e) {
      // The server lost its memory just now: the next try finds that out by itself.
      if (!(e instanceof SyncError && e.code === 'start_over')) throw e;
    }
    if (attempt >= MAX_TRIES) throw new SyncError('busy');
  }
}

async function pull(db: SyncDb, api: SyncApi, keys: GardenKeys, epoch: string): Promise<void> {
  let since = Number((await db.call('syncSettings')).sync_since ?? 0);
  for (let more = true; more; ) {
    const page = await api.pull(epoch, since);
    const records = page.records.map(({ id, version, data }) => ({ name: id, version, json: keys.openRecord(hexToBytes(id), version, fromBase64(data)) }));
    await db.call('syncApply', records, epoch, page.next);
    since = page.next;
    more = page.more;
  }
  await db.call('syncSettle');
}

/** False when another device was first with one of the records: pull, and try again. */
async function push(db: SyncDb, api: SyncApi, keys: GardenKeys, epoch: string): Promise<boolean> {
  for (;;) {
    const pending = await db.call('syncPending', BATCH);
    if (pending.length === 0) return true;
    const batch: { id: string; base: number; data: string }[] = [];
    const sent = new Map<string, (typeof pending)[number]>();
    let bytes = 0;
    for (const record of pending) {
      if (record.picture === 'store') {
        const picture = await db.call('getPhoto', record.id);
        if (picture) {
          const name = keys.photoName(record.id);
          await api.storePhoto(bytesToHex(name), keys.sealPhoto(name, picture.jpeg));
        }
      }
      const name = keys.recordName(record.id);
      const data = keys.sealRecord(name, record.base + 1, record.json);
      if (bytes + data.length > BATCH_BYTES) break;
      bytes += data.length;
      batch.push({ id: bytesToHex(name), base: record.base, data: toBase64(data) });
      sent.set(bytesToHex(name), record);
    }
    const { results } = await api.push(epoch, batch);
    const stored: PushedRecord[] = [];
    for (const { id, ok, version } of results) {
      const record = sent.get(id);
      if (!record || !ok) continue;
      if (record.picture === 'delete') await api.deletePhoto(bytesToHex(keys.photoName(record.id)));
      stored.push({ id: record.id, version, hlc: record.hlc });
    }
    await db.call('syncPushed', stored);
    if (stored.length < batch.length) return false;
  }
}

async function getPictures(db: SyncDb, api: SyncApi, keys: GardenKeys): Promise<void> {
  for (const id of await db.call('syncMissingPictures')) {
    const name = keys.photoName(id);
    try {
      await db.call('syncStorePicture', id, keys.openPhoto(name, await api.photo(bytesToHex(name))));
    } catch (e) {
      // Deleted on another device a moment ago; the next pull brings that.
      if (!(e instanceof SyncError && e.code === 'no_photo')) throw e;
    }
  }
}

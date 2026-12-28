// The user DB's side of sync (shared/sync/SPEC.md §5): which rows have to be pushed, and how rows from other devices are
// merged. Knows nothing of encryption or the network; that is src/lib/sync/engine.ts.
import type { Database } from '@sqlite.org/sqlite-wasm';
import { TABLE_ORDER, TABLES, validateRow, type SyncedRow, type TableName } from './rows.ts';
import { fromBase64, toBase64 } from './base64.ts';
import type { HlcClock } from './ids.ts';

/** A record from the server, decrypted. */
export interface PulledRecord {
  /** Its name on the server, in hex. */
  name: string;
  version: number;
  /** `{"table": …, "row": {…}}` */
  json: string;
}

/** A row that has to be pushed. */
export interface PendingRecord {
  id: string;
  hlc: string;
  /** The version it is based on; 0 when the server does not have it. */
  base: number;
  json: string;
  /** For a photo: whether its picture has to be stored first, or deleted after. */
  picture: 'store' | 'delete' | null;
}

export interface PushedRecord {
  id: string;
  version: number;
  hlc: string;
}

/**
 * The settings of sync. Like all settings they stay on this device.
 * `sync_code` and `sync_root` are in base64, `sync_kept` says that the user kept the code, `sync_old` is the token of the garden this
 * one takes over from, and `sync_last` the moment of the last round that ended well. `sync_device` is the id of this device in hex, and
 * `sync_removed` says that another device removed this one.
 */
export const SYNC_SETTINGS = ['sync_code', 'sync_root', 'sync_kept', 'sync_old', 'sync_last', 'sync_epoch', 'sync_since', 'sync_settle', 'sync_device', 'sync_removed'] as const;
export type SyncSettings = Partial<Record<(typeof SYNC_SETTINGS)[number], string>>;

/** What the repository does for the store. */
export interface StoreHost {
  write<T>(fn: (stamp: { at: string; hlc: string }) => T): T;
  /** Brings the reminders that follow from an event up to date. */
  recomputeReminders(at: string, hlc: string): void;
}

const isTable = (table: unknown): table is TableName => typeof table === 'string' && Object.hasOwn(TABLES, table);

export class SyncStore {
  readonly #db: Database;
  readonly #clock: HlcClock;
  readonly #host: StoreHost;

  constructor(db: Database, clock: HlcClock, host: StoreHost) {
    this.#db = db;
    this.#clock = clock;
    this.#host = host;
  }

  settings(): SyncSettings {
    const rows = this.#db.selectArrays("SELECT key, value FROM setting WHERE key LIKE 'sync!_%' ESCAPE '!'");
    return Object.fromEntries(rows) as SyncSettings;
  }

  /** Undefined removes a setting. */
  set(settings: { [K in keyof SyncSettings]: string | undefined }): void {
    this.#db.transaction(() => this.#set(settings));
  }

  #set(settings: { [K in keyof SyncSettings]: string | undefined }): void {
    for (const [key, value] of Object.entries(settings)) {
      if (value === undefined) this.#db.exec({ sql: 'DELETE FROM setting WHERE key = ?', bind: [key] });
      else this.#db.exec({ sql: 'INSERT INTO setting (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value', bind: [key, value] });
    }
  }

  /** Forgets what the server knows, so that everything is compared and pushed again. */
  startOver(settings: { [K in keyof SyncSettings]: string | undefined }): void {
    this.#db.transaction(() => {
      this.#db.exec('DELETE FROM sync_meta');
      this.#db.exec('DELETE FROM sync_held');
      this.#set({ sync_epoch: undefined, sync_since: undefined, sync_settle: undefined, ...settings });
    });
  }

  // --- Out ---

  /** Rows that changed here since they were last on the server, plants first. */
  pending(limit: number): PendingRecord[] {
    const out: PendingRecord[] = [];
    for (const table of TABLE_ORDER) {
      if (out.length >= limit) break;
      const columns = Object.keys(TABLES[table]);
      const rows = this.#db.selectObjects(
        `SELECT ${columns.map((c) => `t.${c}`).join(', ')}, m.server_version AS _base, m.extra AS _extra
         ${table === 'photo' ? ', EXISTS (SELECT 1 FROM photo_file f WHERE f.photo_id = t.id) AS _picture' : ''}
         FROM ${table} t LEFT JOIN sync_meta m ON m.record_id = t.id
         WHERE m.record_id IS NULL OR m.synced_hlc <> t.hlc ORDER BY t.id LIMIT ?`,
        [limit - out.length]
      );
      for (const { _base, _extra, _picture, ...row } of rows) {
        if (row.cutout) row.cutout = toBase64(row.cutout as Uint8Array);
        const base = Number(_base ?? 0);
        const extra = _extra ? (JSON.parse(String(_extra)) as Record<string, unknown>) : {};
        // A picture never changes: another one is another photo.
        const picture = table !== 'photo' ? null : row.deleted_at !== null ? 'delete' : base === 0 && _picture ? 'store' : null;
        out.push({ id: String(row.id), hlc: String(row.hlc), base, json: JSON.stringify({ table, row: { ...extra, ...row } }), picture });
      }
    }
    return out;
  }

  /** The server has these now. A row that changed in the meantime has another `hlc`, and is pushed again. */
  pushed(records: PushedRecord[]): void {
    this.#db.transaction(() => {
      for (const { id, version, hlc } of records) {
        const table = TABLE_ORDER.find((t) => this.#db.selectValue(`SELECT 1 FROM ${t} WHERE id = ?`, [id]) === 1);
        if (table) this.#meta(id, table, version, hlc);
      }
    });
  }

  // --- In ---

  /** Merges one page, and remembers how far this device is. True when a row changed. */
  apply(records: PulledRecord[], epoch: string, since: number): boolean {
    return this.#db.transaction(() => {
      let changed = false;
      for (const record of records) changed = this.#merge(record) === 'changed' || changed;
      this.#set({ sync_epoch: epoch, sync_since: String(since), ...(changed ? { sync_settle: '1' } : {}) });
      return changed;
    });
  }

  /** At the end of a pull: tries what had to wait, and puts right what two devices did at the same time. True when a row changed. */
  settle(): boolean {
    let changed = this.settings().sync_settle !== undefined;
    this.#db.transaction(() => {
      // A row can wait for another row that waits, but never further than the plant.
      for (let round = 0; round < 2; round++) {
        for (const [name, version, json] of this.#db.selectArrays('SELECT name, version, record FROM sync_held')) {
          changed = this.#merge({ name: String(name), version: Number(version), json: String(json) }) === 'changed' || changed;
        }
      }
    });
    if (!changed) return false;
    this.#host.write(({ at, hlc }) => {
      this.#keepNewest('reminder', 'plant_id, kind', at, hlc);
      this.#keepNewest('photo', 'plant_id', at, hlc);
      // The photo of a plant that another device deleted goes with it.
      this.#db.exec({
        sql: `UPDATE photo SET deleted_at = ?, updated_at = ?, hlc = ?
              WHERE deleted_at IS NULL AND plant_id IN (SELECT id FROM plant WHERE deleted_at IS NOT NULL)`,
        bind: [at, at, hlc]
      });
      this.#db.exec('DELETE FROM photo_file WHERE photo_id IN (SELECT id FROM photo WHERE deleted_at IS NOT NULL)');
      this.#host.recomputeReminders(at, hlc);
      this.#set({ sync_settle: undefined });
    });
    return true;
  }

  /** Two devices can each add a reminder or a photo; the newest stays, on every device the same one. */
  #keepNewest(table: 'reminder' | 'photo', per: string, at: string, hlc: string): void {
    this.#db.exec({
      sql: `UPDATE ${table} SET deleted_at = ?, updated_at = ?, hlc = ? WHERE id IN (
              SELECT id FROM (SELECT id, row_number() OVER (PARTITION BY ${per} ORDER BY hlc DESC) AS n FROM ${table} WHERE deleted_at IS NULL)
              WHERE n > 1)`,
      bind: [at, at, hlc]
    });
  }

  #merge({ name, version, json }: PulledRecord): 'changed' | 'same' | 'held' {
    const hold = (): 'held' => {
      this.#db.exec({
        sql: 'INSERT INTO sync_held (name, version, record) VALUES (?1, ?2, ?3) ON CONFLICT (name) DO UPDATE SET version = ?2, record = ?3 WHERE ?2 >= version',
        bind: [name, version, json]
      });
      return 'held';
    };
    const record = JSON.parse(json) as { table?: unknown; row?: Record<string, unknown> } | null;
    const table = record?.table;
    if (!isTable(table)) return hold();
    const id = String(record?.row?.id);
    const [known, synced] = this.#db.selectArray('SELECT server_version, synced_hlc FROM sync_meta WHERE record_id = ?', [id]) ?? [];
    if (known !== undefined && Number(known) > version) {
      this.#db.exec({ sql: 'DELETE FROM sync_held WHERE name = ? AND version <= ?', bind: [name, version] });
      return 'same';
    }
    const stored = this.#db.selectValue(`SELECT hlc FROM ${table} WHERE id = ?`, [id]);
    const valid = validateRow(table, record?.row);
    if (!valid) {
      // The row here must not be pushed over the newer one that this app cannot read.
      if (stored !== undefined) this.#meta(id, table, version, String(stored));
      return hold();
    }
    const { row, extra } = valid;
    if (table !== 'plant' && this.#db.selectValue('SELECT 1 FROM plant WHERE id = ?', [row.plant_id!]) !== 1) return hold();
    this.#db.exec({ sql: 'DELETE FROM sync_held WHERE name = ?', bind: [name] });
    const hlc = String(row.hlc);
    this.#clock.observe(hlc);
    const newer = stored === undefined || hlc > String(stored);
    if (newer) this.#replace(table, row);
    // Our own change, of which the answer got lost. For a deleted photo the picture still has to go: push it once more.
    const unfinished = table === 'photo' && row.deleted_at !== null && hlc === stored && synced !== hlc;
    this.#meta(id, table, version, unfinished ? '' : hlc, extra);
    return newer ? 'changed' : 'same';
  }

  #replace(table: TableName, row: SyncedRow): void {
    const columns = Object.keys(TABLES[table]);
    this.#db.exec({
      sql: `INSERT INTO ${table} (${columns.join(', ')}) VALUES (${columns.map(() => '?').join(', ')})
            ON CONFLICT (id) DO UPDATE SET ${columns.filter((c) => c !== 'id').map((c) => `${c} = excluded.${c}`).join(', ')}`,
      bind: columns.map((c) => (c === 'cutout' && row[c] ? fromBase64(String(row[c])) : (row[c] ?? null)))
    });
  }

  /** Without `extra`, what was known of a newer app's columns stays. */
  #meta(id: string, table: TableName, version: number, hlc: string, extra?: Record<string, unknown>): void {
    const kept = extra && Object.keys(extra).length > 0 ? JSON.stringify(extra) : null;
    this.#db.exec({
      sql: `INSERT INTO sync_meta (record_id, table_name, server_version, synced_hlc, extra) VALUES (?1, ?2, ?3, ?4, ?5)
            ON CONFLICT (record_id) DO UPDATE SET server_version = ?3, synced_hlc = ?4${extra ? ', extra = ?5' : ''}`,
      bind: [id, table, version, hlc, kept]
    });
  }

  // --- Pictures ---

  /** Photos that came without their picture. */
  missingPictures(): string[] {
    return this.#db.selectValues(
      `SELECT f.id FROM photo f JOIN plant p ON p.id = f.plant_id AND p.deleted_at IS NULL
       WHERE f.deleted_at IS NULL AND NOT EXISTS (SELECT 1 FROM photo_file x WHERE x.photo_id = f.id)`
    ).map(String);
  }

  /** The database refuses what is not a JPEG of at most 2 MiB. */
  storePicture(photoId: string, jpeg: Uint8Array): boolean {
    this.#db.exec({
      sql: 'INSERT OR IGNORE INTO photo_file (photo_id, jpeg) SELECT id, ?2 FROM photo WHERE id = ?1 AND deleted_at IS NULL',
      bind: [photoId, jpeg]
    });
    return this.#db.changes() === 1;
  }
}

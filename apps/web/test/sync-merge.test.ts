import type { Database } from '@sqlite.org/sqlite-wasm';
import { describe, expect, it } from 'vitest';
import shared from '../../../shared/conformance/sync/merge.json' with { type: 'json' };
import { UserRepo } from '../src/lib/userdb/repo.ts';
import { openMemoryUserDb } from './helpers/userdb.ts';

type Row = Record<string, string | number | boolean | null>;
interface Case {
  name: string;
  here?: Record<string, Row[]>;
  known?: { id: string; table: string; version: number; hlc: string }[];
  pulled: { version: number; record: { table: string; row: Row } }[][];
  rows: Record<string, Row[]>;
  push: { id: string; base: number; row: Row }[];
  held?: number;
}
const NOW = () => new Date(shared.now);
const JPEG = Uint8Array.of(0xff, 0xd8, 0xff, 0xe0);

function insert(db: Database, table: string, row: Row): void {
  const all = { ...shared.defaults, ...row } as Row;
  const columns = Object.keys(all);
  db.exec({ sql: `INSERT INTO ${table} (${columns.join(', ')}) VALUES (${columns.map(() => '?').join(', ')})`, bind: Object.values(all) as (string | number | null)[] });
  if (table === 'photo') db.exec({ sql: 'INSERT INTO photo_file (photo_id, jpeg) VALUES (?, ?)', bind: [String(row.id), JPEG] });
}

describe('merging what another device did', () => {
  for (const c of shared.cases as unknown as Case[]) {
    it(c.name, async () => {
      const db = await openMemoryUserDb();
      for (const [table, rows] of Object.entries(c.here ?? {})) for (const row of rows) insert(db, table, row);
      for (const k of c.known ?? []) db.exec({ sql: 'INSERT INTO sync_meta (record_id, table_name, server_version, synced_hlc) VALUES (?, ?, ?, ?)', bind: [k.id, k.table, k.version, k.hlc] });
      const repo = UserRepo.open(db, NOW);
      c.pulled.forEach((page, i) =>
        repo.syncApply(page.map(({ version, record: { table, row } }) => ({ name: `${table}-${row.id}`, version, json: JSON.stringify({ table, row: { ...shared.defaults, ...row } }) })), 'epoch', i + 1)
      );
      repo.syncSettle();
      for (const [table, rows] of Object.entries(c.rows)) {
        const stored = db.selectObjects(`SELECT * FROM ${table} ORDER BY id`);
        expect(stored).toHaveLength(rows.length);
        rows.forEach((row, i) => {
          for (const [column, value] of Object.entries(row)) {
            if (value === '*') expect(stored[i]![column], column).not.toBeNull();
            else expect(stored[i]![column], column).toBe(value);
          }
        });
      }
      const pending = repo.syncPending(100).map((p) => ({ id: p.id, base: p.base, row: (JSON.parse(p.json) as { row: Row }).row }));
      expect(pending.map((p) => [p.id, p.base])).toEqual(c.push.map((p) => [p.id, p.base]));
      c.push.forEach((p, i) => expect(pending[i]!.row).toMatchObject(p.row));
      expect(db.selectValue('SELECT count(*) FROM sync_held')).toBe(c.held ?? 0);
      expect(repo.syncSettings()).toEqual({ sync_epoch: 'epoch', sync_since: String(c.pulled.length) });
    });
  }
});

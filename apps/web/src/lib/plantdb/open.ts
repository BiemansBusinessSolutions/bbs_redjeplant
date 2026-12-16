// Opens plant.db bytes as a read-only in-memory SQLite database (sqlite-wasm), main thread or Node.
import type { Database, Sqlite3Static } from '@sqlite.org/sqlite-wasm';

export type PlantDb = Database;

export function openPlantDb(sqlite3: Sqlite3Static, bytes: Uint8Array): PlantDb {
  const db = new sqlite3.oo1.DB();
  const capi = sqlite3.capi;
  const pointer = sqlite3.wasm.allocFromTypedArray(bytes);
  const rc = capi.sqlite3_deserialize(db, 'main', pointer, bytes.byteLength, bytes.byteLength,
    capi.SQLITE_DESERIALIZE_FREEONCLOSE | capi.SQLITE_DESERIALIZE_READONLY);
  db.checkRc(rc);
  return db;
}

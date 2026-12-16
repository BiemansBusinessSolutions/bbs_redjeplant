// The app's plant DB: loaded once, shared by all screens.
import sqlite3InitModule from '@sqlite.org/sqlite-wasm';
import { cacheStorageBytes, fetchPlantDbBytes } from './load.ts';
import { openPlantDb, type PlantDb } from './open.ts';

class PlantDbState {
  db = $state.raw<PlantDb | undefined>(undefined);
  error = $state<string | undefined>(undefined);
  stale = $state(false);
  #loading: Promise<PlantDb> | undefined;

  load(): Promise<PlantDb> {
    this.#loading ??= (async () => {
      try {
        const [sqlite3, loaded] = await Promise.all([sqlite3InitModule(), fetchPlantDbBytes(fetch, cacheStorageBytes())]);
        const db = openPlantDb(sqlite3, loaded.bytes);
        this.stale = loaded.stale;
        this.db = db;
        return db;
      } catch (e) {
        this.#loading = undefined;
        this.error = e instanceof Error ? e.message : String(e);
        throw e;
      }
    })();
    return this.#loading;
  }
}

export const plantDb = new PlantDbState();

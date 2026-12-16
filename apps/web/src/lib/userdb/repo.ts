// Reads and writes My plants and the care log in the user DB (schema: shared/user-db/migrations).
// Synchronous SQL over an open, migrated database; the worker wraps it (worker.ts).
import type { Database, SqlValue } from '@sqlite.org/sqlite-wasm';
import type { CareEventType } from '@rjp/care-engine';
import { HlcClock, uuidv7 } from './ids.ts';
import { nowUtc } from './time.ts';

export type { CareEventType };

export interface PlantRow {
  id: string;
  speciesId: string | null;
  nickname: string | null;
  location: string | null;
  createdAt: string;
  lastWateredAt: string | null;
  lastFertilisedAt: string | null;
  lastRepottedAt: string | null;
}

export interface CareEventRow {
  id: string;
  plantId: string;
  type: CareEventType;
  occurredAt: string;
  note: string | null;
}

/** Tables that carry an `hlc`; the clock must continue above every value stored in them. */
const HLC_TABLES = ['plant', 'care_event', 'photo', 'observation', 'reminder'] as const;

const lastOf = (type: CareEventType) => `(SELECT e.occurred_at FROM care_event e
     WHERE e.plant_id = p.id AND e.type = '${type}' AND e.deleted_at IS NULL
     ORDER BY e.occurred_at DESC, e.hlc DESC LIMIT 1)`;

const PLANT_SELECT = `SELECT p.id, p.species_id, p.nickname, p.location, p.created_at,
  ${lastOf('watered')} AS last_watered_at, ${lastOf('fertilised')} AS last_fertilised_at,
  ${lastOf('repotted')} AS last_repotted_at
  FROM plant p WHERE p.deleted_at IS NULL`;

type Row = Record<string, SqlValue>;

const text = (v: SqlValue | undefined): string | null => (v === null || v === undefined ? null : String(v));

/** Trimmed text, with an empty result stored as null. */
const clean = (v: string | null | undefined): string | null => {
  const t = v?.trim();
  return t ? t : null;
};

function toPlant(r: Row): PlantRow {
  return {
    id: String(r.id),
    speciesId: text(r.species_id),
    nickname: text(r.nickname),
    location: text(r.location),
    createdAt: String(r.created_at),
    lastWateredAt: text(r.last_watered_at),
    lastFertilisedAt: text(r.last_fertilised_at),
    lastRepottedAt: text(r.last_repotted_at)
  };
}

export class UserRepo {
  readonly #db: Database;
  readonly #clock: HlcClock;
  readonly #now: () => Date;

  constructor(db: Database, clock: HlcClock, now: () => Date = () => new Date()) {
    this.#db = db;
    this.#clock = clock;
    this.#now = now;
  }

  /** Reads or creates this device's id and continues the clock above every stored `hlc`. */
  static open(db: Database, now: () => Date = () => new Date()): UserRepo {
    let deviceId = text(db.selectValue("SELECT value FROM setting WHERE key = 'device_id'"));
    if (!deviceId) {
      deviceId = uuidv7(now().getTime());
      db.exec({ sql: "INSERT INTO setting (key, value) VALUES ('device_id', ?)", bind: [deviceId] });
    }
    const last = text(db.selectValue(`SELECT max(hlc) FROM (${HLC_TABLES.map((t) => `SELECT max(hlc) AS hlc FROM ${t}`).join(' UNION ALL ')})`));
    return new UserRepo(db, new HlcClock(deviceId, last ?? undefined, () => now().getTime()), now);
  }

  /** Runs a write in a transaction with one record timestamp and a fresh hlc. */
  #write<T>(fn: (stamp: { at: string; hlc: string }) => T): T {
    return this.#db.transaction(() => fn({ at: nowUtc(this.#now()), hlc: this.#clock.tick() }));
  }

  addPlant(input: { speciesId: string | null; nickname?: string | null; location?: string | null }): string {
    const id = uuidv7(this.#now().getTime());
    this.#write(({ at, hlc }) =>
      this.#db.exec({
        sql: `INSERT INTO plant (id, species_id, nickname, location, created_at, updated_at, hlc)
              VALUES (?, ?, ?, ?, ?, ?, ?)`,
        bind: [id, input.speciesId, clean(input.nickname), clean(input.location), at, at, hlc]
      })
    );
    return id;
  }

  updatePlant(id: string, patch: { nickname?: string | null; location?: string | null }): void {
    this.#write(({ at, hlc }) => {
      const sets: string[] = [];
      const bind: (string | null)[] = [];
      if (patch.nickname !== undefined) (sets.push('nickname = ?'), bind.push(clean(patch.nickname)));
      if (patch.location !== undefined) (sets.push('location = ?'), bind.push(clean(patch.location)));
      this.#db.exec({
        sql: `UPDATE plant SET ${[...sets, 'updated_at = ?', 'hlc = ?'].join(', ')} WHERE id = ? AND deleted_at IS NULL`,
        bind: [...bind, at, hlc, id]
      });
    });
  }

  deletePlant(id: string): void {
    this.#write(({ at, hlc }) => {
      this.#db.exec({
        sql: 'UPDATE plant SET deleted_at = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL',
        bind: [at, at, hlc, id]
      });
      this.#db.exec({
        sql: 'UPDATE care_event SET deleted_at = ?, updated_at = ?, hlc = ? WHERE plant_id = ? AND deleted_at IS NULL',
        bind: [at, at, hlc, id]
      });
    });
  }

  listPlants(): PlantRow[] {
    return this.#db.selectObjects(`${PLANT_SELECT} ORDER BY p.created_at DESC, p.hlc DESC`).map(toPlant);
  }

  getPlant(id: string): PlantRow | undefined {
    const row = this.#db.selectObject(`${PLANT_SELECT} AND p.id = ?`, [id]);
    return row ? toPlant(row) : undefined;
  }

  logCare(plantId: string, type: CareEventType, occurredAt: string, note?: string | null): string {
    const id = uuidv7(this.#now().getTime());
    this.#write(({ at, hlc }) => {
      const live = this.#db.selectValue('SELECT count(*) FROM plant WHERE id = ? AND deleted_at IS NULL', [plantId]);
      if (live !== 1) throw new Error(`No plant ${plantId}`);
      this.#db.exec({
        sql: `INSERT INTO care_event (id, plant_id, type, occurred_at, note, created_at, updated_at, hlc)
              VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
        bind: [id, plantId, type, occurredAt, clean(note), at, at, hlc]
      });
    });
    return id;
  }

  listCareEvents(plantId: string): CareEventRow[] {
    return this.#db
      .selectObjects(
        `SELECT id, plant_id, type, occurred_at, note FROM care_event
         WHERE plant_id = ? AND deleted_at IS NULL ORDER BY occurred_at DESC, hlc DESC`,
        [plantId]
      )
      .map((r) => ({
        id: String(r.id),
        plantId: String(r.plant_id),
        type: String(r.type) as CareEventType,
        occurredAt: String(r.occurred_at),
        note: text(r.note)
      }));
  }

  deleteCareEvent(id: string): void {
    this.#write(({ at, hlc }) =>
      this.#db.exec({
        sql: 'UPDATE care_event SET deleted_at = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL',
        bind: [at, at, hlc, id]
      })
    );
  }

  /** Brings back a deleted care event (undo of deleteCareEvent); refused when its plant is deleted. */
  restoreCareEvent(id: string): void {
    this.#write(({ at, hlc }) => {
      const live = this.#db.selectValue(
        `SELECT count(*) FROM care_event e JOIN plant p ON p.id = e.plant_id
         WHERE e.id = ? AND p.deleted_at IS NULL`,
        [id]
      );
      if (live !== 1) throw new Error(`No care event ${id} on a live plant`);
      this.#db.exec({
        sql: 'UPDATE care_event SET deleted_at = NULL, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NOT NULL',
        bind: [at, hlc, id]
      });
    });
  }
}

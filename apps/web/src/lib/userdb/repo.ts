// Reads and writes My plants and the care log in the user DB (schema: shared/user-db/migrations).
// Synchronous SQL over an open, migrated database; the worker wraps it (worker.ts).
import type { Database, SqlValue } from '@sqlite.org/sqlite-wasm';
import type { CareEventType } from '@rjp/care-engine';
import { EXPORT_FORMAT, EXPORT_VERSION, TABLE_ORDER, TABLES, validateExport, type ExportRow, type ExportV1 } from './backup.ts';
import { fromBase64, toBase64 } from './base64.ts';
import { HlcClock, uuidv7 } from './ids.ts';
import type { Advice, Answer, Outcome, PastCheck, StoredResult } from '../check/history.ts';
import { waterDue } from '../plants/watering.ts';
import { SyncStore, type PendingRecord, type PulledRecord, type PushedRecord, type SyncSettings } from './sync-store.ts';
import { localDate, nowUtc } from './time.ts';

export type { CareEventType };

export type Light = 'full_sun' | 'bright_indirect' | 'partial_shade' | 'shade';

/** What someone chose for how their plant looks, its size and its place; null is "not filled in". */
export interface PlantLook {
  potColour: string | null;
  potShape: string | null;
  potDecoration: string | null;
  potDecorationColour: string | null;
  potDiameterCm: number | null;
  heightCm: number | null;
  /** Scientific name of the species whose drawing to use. */
  drawing: string | null;
  /** The light where it stands. */
  light: Light | null;
  /** How My plants shows it: `framed` is its photo in a frame, `cutout` the plant without its background; null is the drawing. */
  shownAs: string | null;
}

/** A picture of someone's own plant, already made smaller (photo/shrink.ts). */
export interface Picture {
  jpeg: Uint8Array;
  width: number;
  height: number;
  /** Which part of it is the plant (cutout/mask.ts). */
  cutout?: Uint8Array;
}

export interface PlantRow {
  id: string;
  speciesId: string | null;
  nickname: string | null;
  location: string | null;
  createdAt: string;
  lastWateredAt: string | null;
  /** The last time the soil was still wet when it wanted water. */
  lastWetAt: string | null;
  lastFertilisedAt: string | null;
  lastRepottedAt: string | null;
  look: PlantLook;
  /** The days between waterings the user chose; null is what the app suggests. */
  waterIntervalDays: number | null;
  /** When the user last chose or kept a rhythm (UTC). */
  rhythmSince: string | null;
  /** Its own photo, for `getPhoto`. */
  photoId: string | null;
}

export interface CareEventRow {
  id: string;
  plantId: string;
  type: CareEventType;
  occurredAt: string;
  note: string | null;
}

/** A plant check as the user finished it. */
export interface CheckRecord extends Advice {
  symptom: string;
  answers: Answer[];
  /** With the local offset. */
  occurredAt: string;
}

export interface CheckRow extends PastCheck {
  plantId: string;
  answers: Answer[];
}

export type ReminderKind = 'water' | 'fertilise' | 'repot';

export interface ReminderRow {
  id: string;
  plantId: string;
  kind: ReminderKind;
  intervalDays: number;
  /** Local date, `YYYY-MM-DD`. */
  nextDueAt: string;
}

export interface ImportResult {
  inserted: number;
  updated: number;
  skipped: number;
}

/** The care event that resets each reminder kind. */
export const REMINDER_EVENT: Record<ReminderKind, CareEventType> = { water: 'watered', fertilise: 'fertilised', repot: 'repotted' };
const KIND_OF_EVENT = new Map<string, ReminderKind>([...Object.entries(REMINDER_EVENT).map(([k, t]) => [t, k as ReminderKind] as const), ['soil_wet', 'water']]);
const MAX_INTERVAL_DAYS = 3650;

/** Tables that carry an `hlc`; the clock must continue above every value stored in them. */
const HLC_TABLES = ['plant', 'care_event', 'photo', 'observation', 'reminder'] as const;

const lastOf = (type: CareEventType) => `(SELECT e.occurred_at FROM care_event e
     WHERE e.plant_id = p.id AND e.type = '${type}' AND e.deleted_at IS NULL
     ORDER BY e.occurred_at DESC, e.hlc DESC LIMIT 1)`;

const PLANT_SELECT = `SELECT p.id, p.species_id, p.nickname, p.location, p.created_at,
  p.pot_colour, p.pot_shape, p.pot_decoration, p.pot_decoration_colour, p.pot_diameter_cm, p.height_cm, p.drawing, p.light_at_location,
  p.water_interval_days, p.rhythm_since, p.shown_as,
  -- Only with its picture: with sync, that can come later than the photo's row.
  (SELECT f.id FROM photo f JOIN photo_file x ON x.photo_id = f.id WHERE f.plant_id = p.id AND f.deleted_at IS NULL ORDER BY f.hlc DESC LIMIT 1) AS photo_id,
  ${lastOf('watered')} AS last_watered_at, ${lastOf('soil_wet')} AS last_wet_at, ${lastOf('fertilised')} AS last_fertilised_at,
  ${lastOf('repotted')} AS last_repotted_at
  FROM plant p WHERE p.deleted_at IS NULL`;

type Row = Record<string, SqlValue>;

const text = (v: SqlValue | undefined): string | null => (v === null || v === undefined ? null : String(v));

const int = (v: SqlValue | undefined): number | null => (v === null || v === undefined ? null : Number(v));

/** Trimmed text, with an empty result stored as null. */
const clean = (v: string | null | undefined): string | null => {
  const t = v?.trim();
  return t ? t : null;
};

function checkInterval(days: number): void {
  if (!Number.isInteger(days) || days < 1 || days > MAX_INTERVAL_DAYS) throw new Error(`Invalid interval ${days}`);
}

function toPlant(r: Row): PlantRow {
  return {
    id: String(r.id),
    speciesId: text(r.species_id),
    nickname: text(r.nickname),
    location: text(r.location),
    createdAt: String(r.created_at),
    lastWateredAt: text(r.last_watered_at),
    lastWetAt: text(r.last_wet_at),
    lastFertilisedAt: text(r.last_fertilised_at),
    lastRepottedAt: text(r.last_repotted_at),
    look: {
      potColour: text(r.pot_colour), potShape: text(r.pot_shape), potDecoration: text(r.pot_decoration), potDecorationColour: text(r.pot_decoration_colour),
      potDiameterCm: int(r.pot_diameter_cm), heightCm: int(r.height_cm), drawing: text(r.drawing),
      light: text(r.light_at_location) as Light | null, shownAs: text(r.shown_as)
    },
    waterIntervalDays: int(r.water_interval_days),
    rhythmSince: text(r.rhythm_since),
    photoId: text(r.photo_id)
  };
}

export class UserRepo {
  readonly #db: Database;
  readonly #clock: HlcClock;
  readonly #now: () => Date;
  readonly #sync: SyncStore;

  constructor(db: Database, clock: HlcClock, now: () => Date = () => new Date()) {
    this.#db = db;
    this.#clock = clock;
    this.#now = now;
    this.#sync = new SyncStore(db, clock, {
      write: (fn) => this.#write(fn),
      recomputeReminders: (at, hlc) => {
        for (const r of this.listReminders()) this.#recompute(r.plantId, REMINDER_EVENT[r.kind], at, hlc, true);
      }
    });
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

  /** Replaces the whole look; the database refuses values out of range. */
  setLook(id: string, look: PlantLook): void {
    this.#write(({ at, hlc }) =>
      this.#db.exec({
        sql: `UPDATE plant SET pot_colour = ?, pot_shape = ?, pot_decoration = ?, pot_decoration_colour = ?, pot_diameter_cm = ?, height_cm = ?, drawing = ?,
              light_at_location = ?, shown_as = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL`,
        bind: [look.potColour, look.potShape, look.potDecoration, look.potDecorationColour, look.potDiameterCm, look.heightCm, look.drawing, look.light, look.shownAs, at, hlc, id]
      })
    );
  }

  /** Sets a rhythm of the user's own (null: what the app suggests); a live water reminder follows with `days`. */
  setRhythm(id: string, own: number | null, days: number): void {
    checkInterval(days);
    this.#write(({ at, hlc }) => {
      this.#db.exec({
        sql: 'UPDATE plant SET water_interval_days = ?, rhythm_since = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL',
        bind: [own, at, at, hlc, id]
      });
      this.#db.exec({
        sql: "UPDATE reminder SET interval_days = ?, next_due_at = ?, updated_at = ?, hlc = ? WHERE plant_id = ? AND kind = 'water' AND deleted_at IS NULL",
        bind: [days, this.#dueDate(id, 'water', days), at, hlc, id]
      });
    });
  }

  /** The user keeps the rhythm as it is: offering another one starts from scratch. */
  keepRhythm(id: string): void {
    this.#write((stamp) => this.#rhythmSince(id, stamp));
  }

  #rhythmSince(id: string, { at, hlc }: { at: string; hlc: string }): void {
    this.#db.exec({ sql: 'UPDATE plant SET rhythm_since = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL', bind: [at, at, hlc, id] });
  }

  deletePlant(id: string): void {
    this.#write(({ at, hlc }) => {
      this.#db.exec({
        sql: 'UPDATE plant SET deleted_at = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL',
        bind: [at, at, hlc, id]
      });
      for (const table of ['care_event', 'reminder', 'observation']) {
        this.#db.exec({
          sql: `UPDATE ${table} SET deleted_at = ?, updated_at = ?, hlc = ? WHERE plant_id = ? AND deleted_at IS NULL`,
          bind: [at, at, hlc, id]
        });
      }
      this.#dropPhotos(id, at, hlc);
    });
  }

  // --- The photo of a plant (shared/user-db/README.md, Photos) ---

  /** Tombstones the plant's photos; the pictures themselves are gone for good. */
  #dropPhotos(plantId: string, at: string, hlc: string): void {
    this.#db.exec({ sql: 'DELETE FROM photo_file WHERE photo_id IN (SELECT id FROM photo WHERE plant_id = ?)', bind: [plantId] });
    this.#db.exec({ sql: 'UPDATE photo SET deleted_at = ?, updated_at = ?, hlc = ? WHERE plant_id = ? AND deleted_at IS NULL', bind: [at, at, hlc, plantId] });
  }

  #showAs(plantId: string, shownAs: string | null, at: string, hlc: string): void {
    this.#db.exec({ sql: 'UPDATE plant SET shown_as = ?, updated_at = ?, hlc = ? WHERE id = ?', bind: [shownAs, at, hlc, plantId] });
  }

  /** Stores the plant's photo, in place of the one it had, and shows it. Returns the photo's id. */
  setPhoto(plantId: string, { jpeg, width, height, cutout }: Picture): string {
    const id = uuidv7(this.#now().getTime());
    this.#write(({ at, hlc }) => {
      const live = this.#db.selectValue('SELECT count(*) FROM plant WHERE id = ? AND deleted_at IS NULL', [plantId]);
      if (live !== 1) throw new Error(`No plant ${plantId}`);
      this.#dropPhotos(plantId, at, hlc);
      this.#db.exec({
        sql: 'INSERT INTO photo (id, plant_id, width, height, cutout, created_at, updated_at, hlc) VALUES (?, ?, ?, ?, ?, ?, ?, ?)',
        bind: [id, plantId, width, height, cutout ?? null, at, at, hlc]
      });
      this.#db.exec({ sql: 'INSERT INTO photo_file (photo_id, jpeg) VALUES (?, ?)', bind: [id, jpeg] });
      this.#showAs(plantId, cutout ? 'cutout' : 'framed', at, hlc);
    });
    return id;
  }

  /** Keeps which part of the photo is the plant (shared/cutout/README.md), and shows only that. */
  setCutout(plantId: string, photoId: string, cutout: Uint8Array): void {
    this.#write(({ at, hlc }) => {
      this.#db.exec({ sql: 'UPDATE photo SET cutout = ?, updated_at = ?, hlc = ? WHERE id = ? AND plant_id = ? AND deleted_at IS NULL', bind: [cutout, at, hlc, photoId, plantId] });
      if (this.#db.changes() !== 1) throw new Error('No such photo');
      this.#showAs(plantId, 'cutout', at, hlc);
    });
  }

  removePhoto(plantId: string): void {
    this.#write(({ at, hlc }) => {
      this.#dropPhotos(plantId, at, hlc);
      this.#showAs(plantId, null, at, hlc);
    });
  }

  getPhoto(photoId: string): Picture | undefined {
    const row = this.#db.selectObject('SELECT p.width, p.height, p.cutout, f.jpeg FROM photo p JOIN photo_file f ON f.photo_id = p.id WHERE p.id = ?', [photoId]);
    if (!row) return undefined;
    const picture = { jpeg: row.jpeg as Uint8Array, width: Number(row.width), height: Number(row.height) };
    return row.cutout ? { ...picture, cutout: row.cutout as Uint8Array } : picture;
  }

  // --- Plant checks (shared/user-db/README.md, Plant checks) ---

  /** Keeps a finished check. A later one for the same symptom on the same day replaces it, unless its outcome is known. */
  saveCheck(plantId: string, check: CheckRecord): string {
    return this.#write(({ at, hlc }) => {
      const live = this.#db.selectValue('SELECT count(*) FROM plant WHERE id = ? AND deleted_at IS NULL', [plantId]);
      if (live !== 1) throw new Error(`No plant ${plantId}`);
      const symptoms = JSON.stringify([check.symptom]);
      const values = [check.occurredAt, JSON.stringify(check.answers), check.result, JSON.stringify(check.causes), at, hlc];
      const same = text(this.#db.selectValue(
        `SELECT id FROM observation WHERE plant_id = ? AND symptoms = ? AND substr(occurred_at, 1, 10) = ?
         AND result IS NOT NULL AND outcome IS NULL AND deleted_at IS NULL`,
        [plantId, symptoms, check.occurredAt.slice(0, 10)]
      ));
      if (same) {
        this.#db.exec({
          sql: 'UPDATE observation SET occurred_at = ?, answers = ?, result = ?, causes = ?, updated_at = ?, hlc = ? WHERE id = ?',
          bind: [...values, same]
        });
        return same;
      }
      const id = uuidv7(this.#now().getTime());
      this.#db.exec({
        sql: `INSERT INTO observation (occurred_at, answers, result, causes, updated_at, hlc, id, plant_id, symptoms, source, created_at)
              VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'user', ?)`,
        bind: [...values, id, plantId, symptoms, at]
      });
      return id;
    });
  }

  /** How it went after the check; null takes the answer back. */
  setOutcome(checkId: string, outcome: Outcome | null): void {
    this.#write(({ at, hlc }) =>
      this.#db.exec({
        sql: 'UPDATE observation SET outcome = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL',
        bind: [outcome, at, hlc, checkId]
      })
    );
  }

  deleteCheck(checkId: string): void {
    this.#write(({ at, hlc }) =>
      this.#db.exec({
        sql: 'UPDATE observation SET deleted_at = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL',
        bind: [at, at, hlc, checkId]
      })
    );
  }

  /** Brings back a deleted check (undo of deleteCheck), but not that of a deleted plant. */
  restoreCheck(checkId: string): void {
    this.#write(({ at, hlc }) =>
      this.#db.exec({
        sql: `UPDATE observation SET deleted_at = NULL, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NOT NULL
              AND plant_id IN (SELECT id FROM plant WHERE deleted_at IS NULL)`,
        bind: [at, hlc, checkId]
      })
    );
  }

  /** The checks of one plant, or of all, newest first. */
  listChecks(plantId?: string): CheckRow[] {
    return this.#db
      .selectObjects(
        `SELECT id, plant_id, symptoms, answers, result, causes, occurred_at, outcome FROM observation
         WHERE deleted_at IS NULL AND result IS NOT NULL AND (?1 IS NULL OR plant_id = ?1) ORDER BY occurred_at DESC, hlc DESC`,
        [plantId ?? null]
      )
      .map((r) => ({
        id: String(r.id),
        plantId: String(r.plant_id),
        symptom: (JSON.parse(String(r.symptoms)) as string[])[0]!,
        answers: JSON.parse(String(r.answers ?? '[]')) as Answer[],
        result: String(r.result) as StoredResult,
        causes: JSON.parse(String(r.causes ?? '[]')) as string[],
        occurred_at: String(r.occurred_at),
        outcome: text(r.outcome) as Outcome | null
      }));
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
      this.#recompute(plantId, type, at, hlc);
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
    this.#write(({ at, hlc }) => {
      this.#db.exec({
        sql: 'UPDATE care_event SET deleted_at = ?, updated_at = ?, hlc = ? WHERE id = ? AND deleted_at IS NULL',
        bind: [at, at, hlc, id]
      });
      this.#recomputeForEvent(id, at, hlc);
    });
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
      this.#recomputeForEvent(id, at, hlc);
    });
  }

  // --- Reminders (next_due_at rule: shared/user-db/README.md) ---

  /** The due date for a reminder: the last matching event's local date + interval, else today; for water also after "still wet". */
  #dueDate(plantId: string, kind: ReminderKind, intervalDays: number): string {
    const last = (type: CareEventType) =>
      text(this.#db.selectValue('SELECT max(occurred_at) FROM care_event WHERE plant_id = ? AND type = ? AND deleted_at IS NULL', [plantId, type]));
    return waterDue(last(REMINDER_EVENT[kind]), kind === 'water' ? last('soil_wet') : null, intervalDays) ?? localDate(this.#now());
  }

  /**
   * Brings the plant's live reminder for this event type up to date, inside the caller's write. With `keepToday`, a reminder
   * without an event keeps its date: "due today" would be another date on every device and every day.
   */
  #recompute(plantId: string, type: string, at: string, hlc: string, keepToday = false): void {
    const kind = KIND_OF_EVENT.get(type);
    if (!kind) return;
    const row = this.#db.selectObject(
      'SELECT id, interval_days, next_due_at FROM reminder WHERE plant_id = ? AND kind = ? AND deleted_at IS NULL',
      [plantId, kind]
    );
    if (!row) return;
    if (keepToday && this.#db.selectValue('SELECT 1 FROM care_event WHERE plant_id = ? AND type = ? AND deleted_at IS NULL LIMIT 1', [plantId, REMINDER_EVENT[kind]]) !== 1) return;
    const due = this.#dueDate(plantId, kind, Number(row.interval_days));
    if (due === row.next_due_at) return;
    this.#db.exec({ sql: 'UPDATE reminder SET next_due_at = ?, updated_at = ?, hlc = ? WHERE id = ?', bind: [due, at, hlc, String(row.id)] });
  }

  #recomputeForEvent(eventId: string, at: string, hlc: string): void {
    const e = this.#db.selectObject('SELECT plant_id, type FROM care_event WHERE id = ?', [eventId]);
    if (e) this.#recompute(String(e.plant_id), String(e.type), at, hlc);
  }

  /** Sets (or changes) the plant's reminder of this kind; returns its id. */
  setReminder(plantId: string, kind: ReminderKind, intervalDays: number): string {
    if (!(kind in REMINDER_EVENT)) throw new Error(`Unknown reminder kind ${String(kind)}`);
    checkInterval(intervalDays);
    return this.#write(({ at, hlc }) => {
      const live = this.#db.selectValue('SELECT count(*) FROM plant WHERE id = ? AND deleted_at IS NULL', [plantId]);
      if (live !== 1) throw new Error(`No plant ${plantId}`);
      const due = this.#dueDate(plantId, kind, intervalDays);
      const row = this.#db.selectObject('SELECT id, interval_days FROM reminder WHERE plant_id = ? AND kind = ? AND deleted_at IS NULL', [plantId, kind]);
      if (row) {
        const existing = String(row.id);
        if (kind === 'water' && row.interval_days !== intervalDays) this.#rhythmSince(plantId, { at, hlc });
        this.#db.exec({
          sql: 'UPDATE reminder SET interval_days = ?, next_due_at = ?, updated_at = ?, hlc = ? WHERE id = ?',
          bind: [intervalDays, due, at, hlc, existing]
        });
        return existing;
      }
      const id = uuidv7(this.#now().getTime());
      this.#db.exec({
        sql: `INSERT INTO reminder (id, plant_id, kind, interval_days, next_due_at, created_at, updated_at, hlc)
              VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
        bind: [id, plantId, kind, intervalDays, due, at, at, hlc]
      });
      return id;
    });
  }

  deleteReminder(plantId: string, kind: ReminderKind): void {
    this.#write(({ at, hlc }) =>
      this.#db.exec({
        sql: 'UPDATE reminder SET deleted_at = ?, updated_at = ?, hlc = ? WHERE plant_id = ? AND kind = ? AND deleted_at IS NULL',
        bind: [at, at, hlc, plantId, kind]
      })
    );
  }

  /** Live reminders of live plants (one plant, or all), soonest first. */
  listReminders(plantId?: string): ReminderRow[] {
    return this.#db
      .selectObjects(
        `SELECT r.id, r.plant_id, r.kind, r.interval_days, r.next_due_at FROM reminder r
         JOIN plant p ON p.id = r.plant_id AND p.deleted_at IS NULL
         WHERE r.deleted_at IS NULL AND (?1 IS NULL OR r.plant_id = ?1)
         ORDER BY r.next_due_at, r.kind`,
        [plantId ?? null]
      )
      .map((r) => ({
        id: String(r.id),
        plantId: String(r.plant_id),
        kind: String(r.kind) as ReminderKind,
        intervalDays: Number(r.interval_days),
        nextDueAt: String(r.next_due_at)
      }));
  }

  // --- Sync (sync-store.ts) ---

  syncSettings(): SyncSettings {
    return this.#sync.settings();
  }

  setSyncSettings(settings: { [K in keyof SyncSettings]: string | undefined }): void {
    this.#sync.set(settings);
  }

  syncStartOver(settings: { [K in keyof SyncSettings]: string | undefined }): void {
    this.#sync.startOver(settings);
  }

  syncPending(limit: number): PendingRecord[] {
    return this.#sync.pending(limit);
  }

  syncPushed(records: PushedRecord[]): void {
    this.#sync.pushed(records);
  }

  syncApply(records: PulledRecord[], epoch: string, since: number): boolean {
    return this.#sync.apply(records, epoch, since);
  }

  syncSettle(): boolean {
    return this.#sync.settle();
  }

  syncMissingPictures(): string[] {
    return this.#sync.missingPictures();
  }

  syncStorePicture(photoId: string, jpeg: Uint8Array): boolean {
    return this.#sync.storePicture(photoId, jpeg);
  }

  // --- Backup (format: shared/user-db/EXPORT.md) ---

  #migrations(): string[] {
    return this.#db.selectValues('SELECT name FROM rjp_migration ORDER BY name').map(String);
  }

  /** Every row of the synced tables, tombstones included. Never `setting` or the bookkeeping of sync. */
  exportData(): ExportV1 {
    const rows = (table: string): ExportRow[] =>
      this.#db.selectObjects(`SELECT ${Object.keys(TABLES[table as keyof typeof TABLES]).join(', ')} FROM ${table} ORDER BY id`) as ExportRow[];
    return {
      format: EXPORT_FORMAT,
      version: EXPORT_VERSION,
      exported_at: nowUtc(this.#now()),
      migrations: this.#migrations(),
      plant: rows('plant'),
      care_event: rows('care_event'),
      reminder: rows('reminder'),
      photo: rows('photo').flatMap((row) => {
        const picture = this.getPhoto(String(row.id));
        // Its picture is still to come from another device, and a backup cannot have a photo without one.
        if (!picture && row.deleted_at === null) return [];
        return { ...row, cutout: picture?.cutout ? toBase64(picture.cutout) : null, jpeg: picture ? toBase64(picture.jpeg) : null };
      }),
      observation: rows('observation')
    };
  }

  /**
   * Merges a backup: per id, the row with the larger `hlc` wins, so an old backup cannot bring back
   * something deleted later. All or nothing: a file with any invalid row changes nothing.
   */
  importData(doc: unknown): ImportResult {
    const data = validateExport(doc, this.#migrations());
    const result: ImportResult = { inserted: 0, updated: 0, skipped: 0 };
    this.#db.transaction(() => {
      let maxHlc = '';
      for (const table of TABLE_ORDER) {
        const columns = Object.keys(TABLES[table]);
        for (const row of data[table]) {
          if (table !== 'plant') {
            const parent = this.#db.selectValue('SELECT count(*) FROM plant WHERE id = ?', [row.plant_id ?? null]);
            if (parent !== 1) {
              result.skipped++;
              continue;
            }
          }
          const stored = this.#db.selectValue(`SELECT hlc FROM ${table} WHERE id = ?`, [row.id ?? null]);
          const value = (c: string) => (c === 'cutout' && row[c] ? fromBase64(String(row[c])) : (row[c] ?? null));
          const values = columns.map(value);
          if (stored === undefined) {
            this.#db.exec({ sql: `INSERT INTO ${table} (${columns.join(', ')}) VALUES (${columns.map(() => '?').join(', ')})`, bind: values });
            result.inserted++;
          } else if (String(row.hlc) > String(stored)) {
            const rest = columns.filter((c) => c !== 'id');
            this.#db.exec({
              sql: `UPDATE ${table} SET ${rest.map((c) => `${c} = ?`).join(', ')} WHERE id = ?`,
              bind: [...rest.map(value), row.id ?? null]
            });
            result.updated++;
          } else {
            result.skipped++;
            continue;
          }
          if (table === 'photo') {
            this.#db.exec({ sql: 'DELETE FROM photo_file WHERE photo_id = ?', bind: [row.id ?? null] });
            if (row.jpeg) this.#db.exec({ sql: 'INSERT INTO photo_file (photo_id, jpeg) VALUES (?, ?)', bind: [row.id ?? null, fromBase64(String(row.jpeg))] });
          }
          if (String(row.hlc) > maxHlc) maxHlc = String(row.hlc);
        }
      }
      if (maxHlc) this.#clock.observe(maxHlc);
    });
    // Merged care events can move due dates.
    if (result.inserted + result.updated > 0) {
      this.#write(({ at, hlc }) => {
        for (const r of this.listReminders()) this.#recompute(r.plantId, REMINDER_EVENT[r.kind], at, hlc);
      });
    }
    return result;
  }
}

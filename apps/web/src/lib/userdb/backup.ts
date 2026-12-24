// The export file (shared/user-db/EXPORT.md): its shape and a strict validator for imports.
// An imported file is untrusted: every row is checked field by field before anything is written.

export const EXPORT_FORMAT = 'redjeplant-export';
export const EXPORT_VERSION = 1;

export type Cell = string | number | null;
export type ExportRow = Record<string, Cell>;

export interface ExportV1 {
  format: typeof EXPORT_FORMAT;
  version: typeof EXPORT_VERSION;
  exported_at: string;
  migrations: string[];
  plant: ExportRow[];
  care_event: ExportRow[];
  reminder: ExportRow[];
  photo: ExportRow[];
  observation: ExportRow[];
}

export class ImportError extends Error {
  override name = 'ImportError';
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const UTC = /^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(\.\d{1,9})?Z$/;
const LOCAL = /^\d{4}-[01]\d-[0-3]\dT[0-2]\d:[0-5]\d:[0-5]\d(\.\d{1,9})?(Z|[+-][0-2]\d:[0-5]\d)$/;
const DATE = /^\d{4}-[01]\d-[0-3]\d$/;
const HLC = /^\d{13}-[0-9a-f]{4}-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const MAX_TEXT = 2000;
/** 2 MiB in base64. */
const MAX_JPEG = Math.ceil((2 * 1024 * 1024) / 3) * 4;

type Check = (v: unknown) => boolean;
const str = (re: RegExp): Check => (v) => typeof v === 'string' && re.test(v);
const nullable = (c: Check): Check => (v) => v === null || c(v);
const text: Check = (v) => typeof v === 'string' && v.length <= MAX_TEXT;
const oneOf = (...values: string[]): Check => (v) => typeof v === 'string' && values.includes(v);
/** The shape alone lets month 19 through, and an app that calculates with such a date gets stuck on it. */
const realDate: Check = (v) => {
  if (typeof v !== 'string' || !DATE.test(v)) return false;
  const d = new Date(`${v}T00:00:00Z`);
  return !Number.isNaN(d.getTime()) && d.toISOString().startsWith(v);
};
const realLocal: Check = (v) => {
  if (typeof v !== 'string' || !LOCAL.test(v) || !realDate(v.slice(0, 10)) || Number(v.slice(11, 13)) > 23) return false;
  const offset = /[+-](\d\d):(\d\d)$/.exec(v);
  return !offset || Number(offset[1]) * 60 + Number(offset[2]) <= 18 * 60;
};
/** The user chose or kept a rhythm at this moment: apps compare with it, so it must exist. */
const realUtc: Check = (v) => str(UTC)(v) && realLocal(v);
const intUpTo = (max: number): Check => (v) => Number.isInteger(v) && (v as number) > 0 && (v as number) <= max;
/** A name from a list that may grow; an app that does not know it draws what it would without one. */
const name = str(/^[a-z0-9_]{1,40}$/);
/** Lists of names as the JSON text that is in the database: `["too_wet"]` and `[["soil","wet"]]`, at most 20 long. */
const NAME = '"[a-z0-9_]{1,40}"';
const listOf = (item: string, least: 0 | 1) => str(new RegExp(`^\\[(${item}(,${item}){0,19})${least ? '' : '?'}\\]$`));
const names = listOf(NAME, 0);
/** Base64 of a JPEG: it starts with the bytes ff d8 ff. */
const jpeg: Check = (v) => typeof v === 'string' && v.length <= MAX_JPEG && v.length % 4 === 0 && /^\/9j\/[A-Za-z0-9+/]*={0,2}$/.test(v);

const RECORD = { created_at: str(UTC), updated_at: str(UTC), deleted_at: nullable(str(UTC)), hlc: str(HLC) };

/** Base64 of 8192 bytes (shared/cutout/README.md). */
const cutout = str(/^[A-Za-z0-9+/]{10923}=$/);

/** Columns per table, in insert order, with their checks. */
export const TABLES = {
  plant: {
    id: str(UUID),
    species_id: nullable(str(UUID)),
    nickname: nullable(text),
    location: nullable(text),
    light_at_location: nullable(oneOf('full_sun', 'bright_indirect', 'partial_shade', 'shade')),
    acquired_on: nullable(realDate),
    pot_colour: nullable(name),
    pot_shape: nullable(name),
    pot_decoration: nullable(name),
    pot_decoration_colour: nullable(name),
    pot_diameter_cm: nullable(intUpTo(200)),
    height_cm: nullable(intUpTo(1000)),
    drawing: nullable(text),
    water_interval_days: nullable(intUpTo(3650)),
    rhythm_since: nullable(realUtc),
    shown_as: nullable(name),
    ...RECORD
  },
  care_event: {
    id: str(UUID),
    plant_id: str(UUID),
    type: oneOf('watered', 'soil_wet', 'fertilised', 'repotted', 'moved', 'pruned', 'pest_treated', 'note'),
    occurred_at: realLocal,
    note: nullable(text),
    ...RECORD
  },
  reminder: {
    id: str(UUID),
    plant_id: str(UUID),
    kind: oneOf('water', 'fertilise', 'repot'),
    interval_days: intUpTo(36500),
    next_due_at: realDate,
    ...RECORD
  },
  /** Its picture comes with it as `jpeg`, and lives in a table of its own. */
  photo: {
    id: str(UUID),
    plant_id: str(UUID),
    width: intUpTo(2048),
    height: intUpTo(2048),
    cutout: nullable(cutout),
    ...RECORD
  },
  observation: {
    id: str(UUID),
    plant_id: str(UUID),
    symptoms: listOf(NAME, 1),
    source: oneOf('user', 'photo'),
    occurred_at: realLocal,
    answers: nullable(listOf(`\\[${NAME},${NAME}\\]`, 0)),
    result: nullable(name),
    causes: nullable(names),
    outcome: nullable(oneOf('better', 'same', 'unknown')),
    ...RECORD
  }
} satisfies Record<string, Record<string, Check>>;

export type TableName = keyof typeof TABLES;
export const TABLE_ORDER: TableName[] = ['plant', 'care_event', 'reminder', 'photo', 'observation'];

const MAX_ROWS = 100_000;

/**
 * One row from another device (shared/sync/SPEC.md §5), checked like a row of a backup. `extra` has the columns that this
 * app does not know. Undefined when a value does not pass: a newer app may know what it means.
 */
export function validateRow(table: TableName, row: unknown): { row: ExportRow; extra: Record<string, unknown> } | undefined {
  if (typeof row !== 'object' || row === null || Array.isArray(row)) return undefined;
  const checks = TABLES[table] as Record<string, Check>;
  const clean: ExportRow = {};
  const extra: Record<string, unknown> = {};
  for (const [column, value] of Object.entries(row)) if (!(column in checks)) extra[column] = value;
  for (const [column, check] of Object.entries(checks)) {
    const value = (row as Record<string, unknown>)[column] ?? null;
    if (!check(value)) return undefined;
    clean[column] = value as Cell;
  }
  return { row: clean, extra };
}

/** Checks the whole document; throws ImportError with a readable reason, or returns it typed. */
export function validateExport(doc: unknown, knownMigrations: readonly string[]): ExportV1 {
  if (typeof doc !== 'object' || doc === null || Array.isArray(doc)) throw new ImportError('not a backup file');
  const d = doc as Record<string, unknown>;
  if (d.format !== EXPORT_FORMAT) throw new ImportError('not a backup file');
  if (d.version !== EXPORT_VERSION) throw new ImportError(`unsupported backup version ${String(d.version)}`);
  if (!Array.isArray(d.migrations) || !d.migrations.every((m) => typeof m === 'string')) {
    throw new ImportError('migrations: expected a list of names');
  }
  for (const m of d.migrations as string[]) {
    if (!knownMigrations.includes(m)) throw new ImportError(`made by a newer version of the app (${m})`);
  }
  const out: ExportV1 = {
    format: EXPORT_FORMAT, version: EXPORT_VERSION,
    exported_at: typeof d.exported_at === 'string' ? d.exported_at : '',
    migrations: [...(d.migrations as string[])],
    plant: [], care_event: [], reminder: [], photo: [], observation: []
  };
  for (const table of TABLE_ORDER) {
    const rows = d[table] ?? [];
    if (!Array.isArray(rows) || rows.length > MAX_ROWS) throw new ImportError(`${table}: expected a list`);
    const columns = TABLES[table] as Record<string, Check>;
    out[table] = rows.map((row, i) => {
      if (typeof row !== 'object' || row === null || Array.isArray(row)) throw new ImportError(`${table}[${i}]: expected an object`);
      const r = row as Record<string, unknown>;
      const clean: ExportRow = {};
      for (const [column, check] of Object.entries(columns)) {
        const value = r[column] === undefined && column !== 'id' && column !== 'hlc' ? null : r[column];
        if (!check(value)) throw new ImportError(`${table}[${i}].${column}: invalid value`);
        clean[column] = value as Cell;
      }
      if (table === 'photo') {
        clean.jpeg = clean.deleted_at === null ? (r.jpeg as Cell) : null;
        if (clean.deleted_at === null && !jpeg(r.jpeg)) throw new ImportError(`photo[${i}].jpeg: invalid value`);
      }
      return clean;
    });
  }
  return out;
}

/** `redjeplant-backup-2026-12-16.json` */
export function exportFileName(today: string): string {
  return `redjeplant-backup-${today}.json`;
}

// The rows that go between devices (shared/user-db/README.md, Rows from another device), and a strict check of them.
// They are untrusted: every column is checked before anything is written.

export type Cell = string | number | null;
export type SyncedRow = Record<string, Cell>;

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const UTC = /^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(\.\d{1,9})?Z$/;
const LOCAL = /^\d{4}-[01]\d-[0-3]\dT[0-2]\d:[0-5]\d:[0-5]\d(\.\d{1,9})?(Z|[+-][0-2]\d:[0-5]\d)$/;
const DATE = /^\d{4}-[01]\d-[0-3]\d$/;
const HLC = /^\d{13}-[0-9a-f]{4}-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const MAX_TEXT = 2000;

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
  /** Its picture travels by itself, and lives in a table of its own. */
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

/**
 * One row from another device (shared/sync/SPEC.md §5), checked. `extra` has the columns that this
 * app does not know. Undefined when a value does not pass: a newer app may know what it means.
 */
export function validateRow(table: TableName, row: unknown): { row: SyncedRow; extra: Record<string, unknown> } | undefined {
  if (typeof row !== 'object' || row === null || Array.isArray(row)) return undefined;
  const checks = TABLES[table] as Record<string, Check>;
  const clean: SyncedRow = {};
  const extra: Record<string, unknown> = {};
  for (const [column, value] of Object.entries(row)) if (!(column in checks)) extra[column] = value;
  for (const [column, check] of Object.entries(checks)) {
    const value = (row as Record<string, unknown>)[column] ?? null;
    if (!check(value)) return undefined;
    clean[column] = value as Cell;
  }
  return { row: clean, extra };
}

// The plant check ("Red mij"): walks the ready-made question routes in the plant DB (shared/plant-db/README.md).
// All knowledge is in the data; this only follows the answers and finds the words that fit the plant.
import type { Lang } from '../plantdb/query.ts';
import type { PlantDb } from '../plantdb/open.ts';

export type Season = 'growing' | 'autumn' | 'winter';
const RESULTS = ['one', 'two', 'open', 'feel_soil_first', 'normal'] as const;
export type ResultKind = (typeof RESULTS)[number];

export interface CheckPlant {
  /** Versions of a text, the most specific first (`<key>@<scope>`). */
  scopes: string[];
  /** The plant's name as it stands in the middle of a sentence. */
  name: string;
  routes: number;
}
export interface Question { type: 'question'; id: string; answers: { id: string; node: number }[] }
export interface Result {
  type: 'result';
  kind: ResultKind;
  /** The likeliest first. */
  causes: string[];
  /** Only for `normal`: where to go on when there is something else. */
  next?: number;
}
export type Step = Question | Result;

/** April to September, October and November, December to March. `date` is YYYY-MM-DD. */
export function seasonOf(date: string): Season {
  const month = Number(date.slice(5, 7));
  return month >= 4 && month <= 9 ? 'growing' : month === 10 || month === 11 ? 'autumn' : 'winter';
}

/** Undefined for an unknown plant and for an older database without the check. */
export function checkPlant(db: PlantDb, speciesId: string, lang: Lang): CheckPlant | undefined {
  if (!db.selectObjects("SELECT name FROM pragma_table_info('species_check') WHERE name = 'name_nl'").length) return undefined;
  const [r] = db.selectObjects(
    `SELECT s.scientific_name, c.plant_group, c.leaf_cycle, c.place, c.name_nl, c.name_en, c.routes
       FROM species_check c JOIN species s ON s.id = c.species_id WHERE c.species_id = $id`, { $id: speciesId });
  return r && {
    scopes: [String(r.scientific_name).split(' ')[0]!, String(r.plant_group), String(r.leaf_cycle), String(r.place)],
    name: String(lang === 'nl' ? r.name_nl : r.name_en),
    routes: Number(r.routes)
  };
}

/** The symptoms this plant can have, in the order of the tiles, each with the first step of its route. */
export function symptomsOf(db: PlantDb, plant: CheckPlant, season: Season): { id: string; node: number }[] {
  const order = ['yellow_leaves', 'drooping', 'brown_leaves', 'dull_leaves', 'small_leaves', 'leaf_drop', 'spots', 'pests', 'other'];
  return db.selectObjects('SELECT symptom, node FROM check_route WHERE routes = $routes AND season = $season',
    { $routes: plant.routes, $season: season })
    .map((r) => ({ id: String(r.symptom), node: Number(r.node) }))
    .sort((a, b) => order.indexOf(a.id) - order.indexOf(b.id));
}

export function stepAt(db: PlantDb, node: number): Step {
  const [row] = db.selectObjects('SELECT body FROM check_node WHERE id = $id', { $id: node });
  if (!row) throw new Error(`plant check: no node ${node}`);
  const [first, ...rest] = JSON.parse(String(row.body)) as [string, ...(string | number | null)[]];
  const kind = RESULTS.find((r) => r === first);
  if (kind === 'normal') return { type: 'result', kind, causes: [], next: rest[0] as number };
  if (kind) return { type: 'result', kind, causes: rest as string[] };
  const [question] = db.selectObjects('SELECT answers FROM check_question WHERE id = $id', { $id: first });
  if (!question) throw new Error(`plant check: no question ${first}`);
  const answers = (JSON.parse(String(question.answers)) as string[])
    .flatMap((id, i) => (typeof rest[i] === 'number' ? [{ id, node: rest[i] }] : []));
  return { type: 'question', id: first, answers };
}

/** The most specific version of a text for this plant; undefined when there is none. */
export function checkText(messages: Record<string, string>, key: string, plant: CheckPlant): string | undefined {
  const scope = plant.scopes.find((s) => messages[`${key}@${s}`] !== undefined);
  return (scope ? messages[`${key}@${scope}`] : messages[key])?.replaceAll('{plant}', plant.name);
}

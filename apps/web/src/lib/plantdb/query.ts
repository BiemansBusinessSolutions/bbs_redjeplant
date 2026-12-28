// Read queries on the plant DB (schema: shared/plant-db/schema.sql). Pure functions over an open DB.
import type { Language } from '../i18n/core.ts';
import type { PlantDb } from './open.ts';

export type Lang = Language;
type Row = Record<string, unknown>;

export interface SpeciesHit {
  id: string;
  scientificName: string;
  primaryName: string;
  matchedName: string;
  /** URL path of the square thumbnail, if the species has a photo. */
  thumb?: string;
  /** What a plant label shows at a glance, if the species has a care profile. */
  care?: Pick<CareProfile, 'water_need' | 'light' | 'toxicity_pets'>;
}

/** An open-licensed photo, shown with its attribution. */
export interface SpeciesImage {
  id: string;
  url: string;
  thumb: string;
  width: number;
  height: number;
  licence: string;
  attribution: string;
  sourceUrl: string;
}

export interface CareProfile {
  water_need: 'low' | 'medium' | 'high';
  soil_moisture: 'dry_between' | 'slightly_moist' | 'moist';
  light: 'full_sun' | 'bright_indirect' | 'partial_shade' | 'shade';
  temp_min_c: number | null;
  temp_max_c: number | null;
  humidity: 'low' | 'medium' | 'high';
  repot_interval_months: number;
  fertilize_weeks: number | null;
  toxicity_pets: 'none' | 'mild' | 'toxic' | 'unknown';
  toxicity_children: 'none' | 'mild' | 'toxic' | 'unknown';
  category: 'indoor' | 'outdoor' | 'both';
  hardiness: 'hardy' | 'half_hardy' | 'tender';
  difficulty: 'easy' | 'medium' | 'hard';
  confidence: 'high' | 'medium' | 'low';
}

export interface Species {
  id: string;
  scientificName: string;
  family: string | null;
  primaryName: string;
  names: Record<Lang | 'la', string[]>;
  care: CareProfile | undefined;
  /** The reference photo first, then the others in the order of the data. */
  images: SpeciesImage[];
  /** The description, without the sections that this plant does not have. */
  about: { section: AboutSection; text: string }[];
  sources: { field: string | null; source: string; licence: string; retrievedOn: string; url: string | null }[];
}

/** In the order of the page. */
const ABOUT_SECTIONS = ['about', 'looks', 'origin', 'wild', 'name'] as const;
export type AboutSection = (typeof ABOUT_SECTIONS)[number];

const MAX_RESULTS = 50;

// Each filter is a condition on care_profile (c). A species without a profile matches no filter.
const FILTER_SQL = {
  indoor: "c.category IN ('indoor', 'both')",
  outdoor: "c.category IN ('outdoor', 'both')",
  dry: "c.water_need = 'low'",
  // Only plants known to be safe: 'unknown' must never pass as not toxic.
  petsafe: "c.toxicity_pets = 'none'",
  easy: "c.difficulty = 'easy'"
} as const;
export type SpeciesFilter = keyof typeof FILTER_SQL;
export const SPECIES_FILTERS = Object.keys(FILTER_SQL) as SpeciesFilter[];

export function stripAccents(s: string): string {
  return s.normalize('NFKD').replace(/\p{M}/gu, '');
}

/** A primary name in the UI language, falling back to the scientific name. */
const PRIMARY = `coalesce(
  (SELECT name FROM species_name WHERE species_id = s.id AND lang = $lang AND is_primary = 1),
  s.scientific_name)`;

/** All species that pass every filter, by name in the UI language. */
export function browseSpecies(db: PlantDb, filters: readonly SpeciesFilter[], lang: Lang): SpeciesHit[] {
  const where = filters.length ? `WHERE ${filters.map((f) => FILTER_SQL[f]).join(' AND ')}` : '';
  const hits = db.selectObjects(
    `SELECT s.id, s.scientific_name, ${PRIMARY} AS primary_name
       FROM species s LEFT JOIN care_profile c ON c.species_id = s.id ${where}`, { $lang: lang })
    .map((r): SpeciesHit => {
      const primaryName = String(r.primary_name);
      return { id: String(r.id), scientificName: String(r.scientific_name), primaryName, matchedName: primaryName };
    })
    .sort((a, b) => a.primaryName.localeCompare(b.primaryName, lang));
  return withLabels(db, hits);
}

/** Species whose name matches the query and that pass every filter, best match first. */
export function searchSpecies(db: PlantDb, query: string, lang: Lang, filters: readonly SpeciesFilter[] = []): SpeciesHit[] {
  const q = query.trim().replace(/\s+/g, ' ');
  if (!q) return [];
  const plain = stripAccents(q);
  let rows: Row[];
  if ([...plain].length >= 3) {
    // Trigram FTS: each variant is one quoted phrase, so FTS syntax in the input is just text.
    const phrase = (v: string) => `"${v.replaceAll('"', '""')}"`;
    const match = [...new Set([q, plain])].map(phrase).join(' OR ');
    rows = db.selectObjects(
      `SELECT s.id, s.scientific_name, f.name AS matched, ${PRIMARY} AS primary_name
         FROM fts_species f JOIN species s ON s.id = f.species_id
        WHERE fts_species MATCH $match`, { $match: match, $lang: lang });
  } else {
    const like = `${plain.replace(/[\\%_]/g, (c) => `\\${c}`)}%`;
    rows = db.selectObjects(
      `SELECT s.id, s.scientific_name, n.name AS matched, ${PRIMARY} AS primary_name
         FROM species_name n JOIN species s ON s.id = n.species_id
        WHERE n.name LIKE $like ESCAPE '\\'`, { $like: like, $lang: lang });
  }
  if (filters.length) {
    const allowed = new Set(db.selectObjects(
      `SELECT c.species_id FROM care_profile c WHERE ${filters.map((f) => FILTER_SQL[f]).join(' AND ')}`)
      .map((r) => String(r.species_id)));
    rows = rows.filter((r) => allowed.has(String(r.id)));
  }
  return withLabels(db, rank(rows, plain));
}

/** Adds the thumbnail and the care facts that the plant label shows. */
function withLabels(db: PlantDb, hits: SpeciesHit[]): SpeciesHit[] {
  if (!hits.length) return hits;
  const ids = hits.map((h) => h.id);
  const thumbs = primaryThumbs(db, ids);
  const care = new Map(db.selectObjects(
    `SELECT species_id, water_need, light, toxicity_pets FROM care_profile
      WHERE species_id IN (${ids.map((_, i) => `$id${i}`).join(', ')})`,
    Object.fromEntries(ids.map((id, i) => [`$id${i}`, id])))
    .map(({ species_id, ...facts }) => [String(species_id), facts as unknown as NonNullable<SpeciesHit['care']>]));
  for (const hit of hits) {
    const thumb = thumbs.get(hit.id);
    if (thumb) hit.thumb = thumb;
    const facts = care.get(hit.id);
    if (facts) hit.care = facts;
  }
  return hits;
}

const columns = new WeakMap<PlantDb, Map<string, boolean>>();

/** An older cached copy of the database can miss columns and tables. */
function hasColumn(db: PlantDb, table: string, column: string): boolean {
  const known = columns.get(db) ?? new Map<string, boolean>();
  columns.set(db, known);
  const key = `${table}.${column}`;
  let has = known.get(key);
  if (has === undefined) {
    has = db.selectObjects('SELECT name FROM pragma_table_info($table) WHERE name = $column', { $table: table, $column: column }).length > 0;
    known.set(key, has);
  }
  return has;
}

const hasPhotos = (db: PlantDb): boolean => hasColumn(db, 'species_image', 'thumb_path');

function primaryThumbs(db: PlantDb, ids: string[]): Map<string, string> {
  if (!ids.length || !hasPhotos(db)) return new Map();
  const params = Object.fromEntries(ids.map((id, i) => [`$id${i}`, id]));
  const rows = db.selectObjects(
    `SELECT species_id, thumb_path FROM species_image
      WHERE is_primary = 1 AND species_id IN (${ids.map((_, i) => `$id${i}`).join(', ')})`, params);
  return new Map(rows.map((r) => [String(r.species_id), String(r.thumb_path)]));
}

function images(db: PlantDb, id: string): SpeciesImage[] {
  if (!hasPhotos(db)) return [];
  return db.selectObjects(
    `SELECT id, url_path, thumb_path, width, height, licence, attribution, source_url FROM species_image
      WHERE species_id = $id ORDER BY is_primary DESC, rowid`, { $id: id })
    .map((r) => ({
      id: String(r.id), url: String(r.url_path), thumb: String(r.thumb_path), width: Number(r.width), height: Number(r.height),
      licence: String(r.licence), attribution: String(r.attribution), sourceUrl: String(r.source_url)
    }));
}

function about(db: PlantDb, id: string, lang: Lang): Species['about'] {
  if (!hasColumn(db, 'species_text', 'section')) return [];
  const texts = new Map(db.selectObjects(
    'SELECT section, text FROM species_text WHERE species_id = $id AND lang = $lang', { $id: id, $lang: lang })
    .map((r) => [String(r.section), String(r.text)]));
  return ABOUT_SECTIONS.flatMap((section) => {
    const text = texts.get(section);
    return text ? [{ section, text }] : [];
  });
}

function rank(rows: Row[], plainQuery: string): SpeciesHit[] {
  const needle = plainQuery.toLowerCase();
  const best = new Map<string, { hit: SpeciesHit; score: number }>();
  for (const r of rows) {
    const hit: SpeciesHit = {
      id: String(r.id), scientificName: String(r.scientific_name),
      primaryName: String(r.primary_name), matchedName: String(r.matched)
    };
    const matched = stripAccents(hit.matchedName).toLowerCase();
    const primary = stripAccents(hit.primaryName).toLowerCase();
    // Lower is better: matched the shown name, then a name starting with the query, then shorter names.
    const score = (primary.includes(needle) ? 0 : 1000) + (matched.startsWith(needle) ? 0 : 500) + matched.length;
    const seen = best.get(hit.id);
    if (!seen || score < seen.score) {
      if (primary.includes(needle)) hit.matchedName = hit.primaryName;
      best.set(hit.id, { hit, score });
    }
  }
  return [...best.values()]
    .sort((a, b) => a.score - b.score || a.hit.primaryName.localeCompare(b.hit.primaryName))
    .slice(0, MAX_RESULTS)
    .map((b) => b.hit);
}

export function getSpecies(db: PlantDb, id: string, lang: Lang): Species | undefined {
  const [s] = db.selectObjects(
    `SELECT s.id, s.scientific_name, s.family, ${PRIMARY} AS primary_name FROM species s WHERE s.id = $id`,
    { $id: id, $lang: lang });
  if (!s) return undefined;
  const names: Species['names'] = { nl: [], en: [], fr: [], de: [], la: [] };
  for (const n of db.selectObjects(
    'SELECT lang, name FROM species_name WHERE species_id = $id ORDER BY is_primary DESC, rowid', { $id: id })) {
    names[n.lang as keyof Species['names']].push(String(n.name));
  }
  const [care] = db.selectObjects(
    `SELECT water_need, soil_moisture, light, temp_min_c, temp_max_c, humidity, repot_interval_months, fertilize_weeks,
            toxicity_pets, toxicity_children, category, hardiness, difficulty, confidence
       FROM care_profile WHERE species_id = $id`, { $id: id });
  const sources = db.selectObjects(
    'SELECT field, source, licence, retrieved_on, url FROM provenance WHERE entity_id = $id ORDER BY source', { $id: id })
    .map((p) => ({
      field: p.field === null ? null : String(p.field), source: String(p.source), licence: String(p.licence),
      retrievedOn: String(p.retrieved_on), url: p.url === null ? null : String(p.url)
    }));
  return {
    id: String(s.id), scientificName: String(s.scientific_name), family: s.family === null ? null : String(s.family),
    primaryName: String(s.primary_name), names, care: care as unknown as CareProfile | undefined,
    images: images(db, id), about: about(db, id, lang), sources
  };
}

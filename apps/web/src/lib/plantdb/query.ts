// Read queries on the plant DB (schema: shared/plant-db/schema.sql). Pure functions over an open DB.
import type { PlantDb } from './open.ts';

export type Lang = 'nl' | 'en';
type Row = Record<string, unknown>;

export interface SpeciesHit {
  id: string;
  scientificName: string;
  primaryName: string;
  matchedName: string;
  /** URL path of the square thumbnail, if the species has a photo. */
  thumb?: string;
}

/** A reference photo (schema v2): an open-licensed photo, shown with its attribution. */
export interface SpeciesImage {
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
  names: Record<'nl' | 'en' | 'la', string[]>;
  care: CareProfile | undefined;
  image: SpeciesImage | undefined;
  sources: { field: string | null; source: string; licence: string; retrievedOn: string; url: string | null }[];
}

const MAX_RESULTS = 50;

export function stripAccents(s: string): string {
  return s.normalize('NFKD').replace(/\p{M}/gu, '');
}

/** A primary name in the UI language, falling back to the scientific name. */
const PRIMARY = `coalesce(
  (SELECT name FROM species_name WHERE species_id = s.id AND lang = $lang AND is_primary = 1),
  s.scientific_name)`;

export function searchSpecies(db: PlantDb, query: string, lang: Lang): SpeciesHit[] {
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
  const hits = rank(rows, plain);
  const thumbs = primaryThumbs(db, hits.map((h) => h.id));
  for (const hit of hits) {
    const thumb = thumbs.get(hit.id);
    if (thumb) hit.thumb = thumb;
  }
  return hits;
}

const photoSupport = new WeakMap<PlantDb, boolean>();

/** False for a schema-v1 database (an older cached copy): it has no photo columns. */
function hasPhotos(db: PlantDb): boolean {
  let known = photoSupport.get(db);
  if (known === undefined) {
    known = db.selectObjects("SELECT name FROM pragma_table_info('species_image') WHERE name = 'thumb_path'").length > 0;
    photoSupport.set(db, known);
  }
  return known;
}

function primaryThumbs(db: PlantDb, ids: string[]): Map<string, string> {
  if (!ids.length || !hasPhotos(db)) return new Map();
  const params = Object.fromEntries(ids.map((id, i) => [`$id${i}`, id]));
  const rows = db.selectObjects(
    `SELECT species_id, thumb_path FROM species_image
      WHERE is_primary = 1 AND species_id IN (${ids.map((_, i) => `$id${i}`).join(', ')})`, params);
  return new Map(rows.map((r) => [String(r.species_id), String(r.thumb_path)]));
}

function primaryImage(db: PlantDb, id: string): SpeciesImage | undefined {
  if (!hasPhotos(db)) return undefined;
  const [r] = db.selectObjects(
    `SELECT url_path, thumb_path, width, height, licence, attribution, source_url FROM species_image
      WHERE species_id = $id ORDER BY is_primary DESC, id LIMIT 1`, { $id: id });
  return r && {
    url: String(r.url_path), thumb: String(r.thumb_path), width: Number(r.width), height: Number(r.height),
    licence: String(r.licence), attribution: String(r.attribution), sourceUrl: String(r.source_url)
  };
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
  const names: Species['names'] = { nl: [], en: [], la: [] };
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
    image: primaryImage(db, id), sources
  };
}

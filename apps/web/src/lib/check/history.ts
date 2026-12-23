// What earlier plant checks and the care log mean for the next check. The rules are in shared/user-db/README.md (Plant
// checks); the vectors in shared/conformance/checks/ hold for every app.
import type { ResultKind } from './check.ts';

export type StoredResult = Exclude<ResultKind, 'normal'> | 'changed' | 'nothing_left';
export type Outcome = 'better' | 'same' | 'unknown';
export interface Advice { result: StoredResult; causes: string[] }
/** Question and answer, both names from the plant DB. */
export type Answer = readonly [question: string, answer: string];
export interface PastCheck extends Advice {
  id: string;
  symptom: string;
  /** With the local offset; the first ten characters are the user's date. */
  occurred_at: string;
  /** How it went after the advice; null as long as nobody asked. */
  outcome: Outcome | null;
}

const ASK_AFTER = 14;
const ASK_UNTIL = 60;
const COUNTS_FOR = 120;
const MOVED_FOR = 21;

/** Answers that show a cause itself: with one of these it is still there, also when the advice did not help. */
const SEEN: Record<string, string[]> = {
  too_wet: ['soil.wet', 'touch.mushy', 'roots.mushy'],
  too_dry: ['soil.dry', 'touch.wrinkled', 'roots.silver'],
  too_dark: ['light.dark'],
  too_sunny: ['light.sun'],
  spider_mites: ['pest.web', 'pest_kind.web'],
  sap_pests: ['pest.sticky'],
  mealybugs: ['pest_kind.fluff'],
  scale: ['pest_kind.bumps'],
  aphids: ['pest_kind.lice'],
  fungus_gnats: ['pest_kind.flies'],
  box_moth: ['pest_kind.caterpillars', 'caterpillars.yes'],
  eaten: ['pest_kind.holes', 'spot_look.holes']
};
const LIGHT: Record<string, string> = { full_sun: 'sun', bright_indirect: 'bright', partial_shade: 'half', shade: 'dark' };

const days = (from: string, to: string) => Math.round((Date.parse(to.slice(0, 10)) - Date.parse(from.slice(0, 10))) / 86_400_000);

/** The advice for this result, now that some causes were tried and did not help. */
export function review(result: Advice, symptom: string, answers: readonly Answer[], past: readonly PastCheck[], today: string): Advice {
  const now = answers.map(([question, answer]) => `${question}.${answer}`);
  const tried = new Set(past
    .filter((p) => p.symptom === symptom && p.outcome === 'same' && days(p.occurred_at, today) <= COUNTS_FOR)
    // Of two causes, the advice was to start with the first.
    .flatMap((p) => (p.result === 'two' ? p.causes.slice(0, 1) : p.causes))
    .filter((cause) => !SEEN[cause]?.some((s) => now.includes(s))));
  const left = result.causes.filter((c) => !tried.has(c));
  const named = result.result === 'one' ? 1 : result.causes.length;
  if (result.result === 'feel_soil_first') return { result: 'feel_soil_first', causes: left };
  if (!result.causes.slice(0, named).some((c) => tried.has(c))) return { result: result.result, causes: result.causes.slice(0, named) };
  return left.length ? { result: 'changed', causes: left.slice(0, named) } : { result: 'nothing_left', causes: [] };
}

/** Answers that the app has already, per question. */
export function knownAnswers(light: string | null, events: readonly { type: string; occurred_at: string }[], today: string): Record<string, string> {
  const since = (types: string[], from: number) => events.some((e) => types.includes(e.type) && days(e.occurred_at, today) <= from);
  const season = `${Number(today.slice(0, 4)) - (today.slice(5) < '04-01' ? 1 : 0)}-04-01`;
  return {
    ...(light && LIGHT[light] ? { light: LIGHT[light] } : {}),
    ...(since(['moved', 'repotted'], MOVED_FOR) ? { change: 'moved' } : {}),
    // Fresh soil counts as food.
    ...(since(['fertilised', 'repotted'], days(season, today)) ? { fed: 'season' } : {}),
    ...(since(['soil_wet'], 0) ? { soil: 'wet' } : {})
  };
}

/** The last check, when it is time to ask how it went. */
export function followUp<T extends PastCheck>(past: readonly T[], today: string): T | undefined {
  const last = past.reduce<T | undefined>((a, b) => (!a || Date.parse(b.occurred_at) > Date.parse(a.occurred_at) ? b : a), undefined);
  if (!last || last.outcome || !last.causes.length || last.result === 'feel_soil_first') return undefined;
  const ago = days(last.occurred_at, today);
  return ago >= ASK_AFTER && ago <= ASK_UNTIL ? last : undefined;
}

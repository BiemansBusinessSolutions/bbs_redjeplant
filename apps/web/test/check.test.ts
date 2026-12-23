import { beforeAll, describe, expect, it } from 'vitest';
import { checkPlant, checkText, seasonOf, stepAt, symptomsOf, type CheckPlant, type Step } from '../src/lib/check/check.ts';
import { CHECK_MESSAGES } from '../src/lib/check/messages.ts';
import type { PlantDb } from '../src/lib/plantdb/open.ts';
import { searchSpecies } from '../src/lib/plantdb/query.ts';
import { openBuiltPlantDb } from './helpers/plantdb.ts';

let db: PlantDb;
beforeAll(async () => {
  db = await openBuiltPlantDb();
}, 60_000);

const plant = (name: string, lang: 'nl' | 'en' = 'nl'): CheckPlant => checkPlant(db, searchSpecies(db, name, lang)[0]!.id, lang)!;

/** Follows the answers to the result; a question that is not in `given` gets "I don't know". */
function walk(p: CheckPlant, symptom: string, given: Record<string, string>): Step {
  let step = stepAt(db, symptomsOf(db, p, 'growing').find((s) => s.id === symptom)!.node);
  while (step.type === 'question') {
    const { id, answers } = step;
    step = stepAt(db, answers.find((a) => a.id === (given[id] ?? 'unknown'))!.node);
  }
  return step;
}

describe('the plant check', () => {
  it('knows the seasons of the routes', () => {
    expect(['2026-03-31', '2026-04-01', '2026-09-30', '2026-10-01', '2026-11-30', '2026-12-01'].map(seasonOf))
      .toEqual(['winter', 'growing', 'growing', 'autumn', 'autumn', 'winter']);
  });

  it('never says too little water when nobody felt the soil', () => {
    expect(walk(plant('calathea orbifolia'), 'drooping', {})).toMatchObject({ kind: 'feel_soil_first' });
    expect(walk(plant('calathea orbifolia'), 'drooping', { soil: 'dry', change: 'no' })).toMatchObject({ kind: 'one', causes: expect.arrayContaining(['too_dry']) });
    expect(walk(plant('calathea orbifolia'), 'yellow_leaves', { soil: 'wet', pest: 'none' })).toMatchObject({ kind: 'one', causes: expect.arrayContaining(['too_wet']) });
  });

  it('asks what fits the plant', () => {
    const first = (name: string, symptom: string) => {
      const step = stepAt(db, symptomsOf(db, plant(name), 'growing').find((s) => s.id === symptom)!.node);
      return step.type === 'question' ? step.id : step.kind;
    };
    expect(first('konijnenoorcactus', 'brown_leaves')).toBe('touch');
    expect(first('vlinderorchidee', 'yellow_leaves')).toBe('roots');
    expect(first('buxus', 'leaf_drop')).toBe('caterpillars');
  });

  it('calls a bare maple in winter normal, and can go on', () => {
    const maple = plant('japanse esdoorn');
    const step = stepAt(db, symptomsOf(db, maple, 'winter').find((s) => s.id === 'leaf_drop')!.node);
    expect(step).toMatchObject({ kind: 'normal' });
    expect(step.type === 'result' && stepAt(db, step.next!).type).toBe('question');
    expect(checkText(CHECK_MESSAGES.nl, 'result.normal.text', maple)).toMatch(/^Je Japanse esdoorn verliest/);
  });

  it('does not ask a cactus about its leaves', () => {
    const cactus = plant('konijnenoorcactus');
    expect(symptomsOf(db, cactus, 'growing').map((s) => s.id)).not.toContain('leaf_drop');
    expect(checkText(CHECK_MESSAGES.nl, 'symptom.yellow_leaves', cactus)).toBe('Wordt geel');
  });

  it('takes the most specific text and fills in the name', () => {
    const calathea = plant('calathea orbifolia', 'en');
    expect(checkText({ a: 'x {plant}', 'a@prayer_plant': 'y {plant}', 'a@Goeppertia': 'z {plant}' }, 'a', calathea)).toBe('z calathea orbifolia');
    expect(checkText({ a: 'x' }, 'a', calathea)).toBe('x');
    expect(checkText({}, 'a', calathea)).toBeUndefined();
  });
});

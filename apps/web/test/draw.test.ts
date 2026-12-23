import { describe, expect, it } from 'vitest';
import { drawPlant, plantSpots } from '../src/lib/draw/plant.ts';
import { DRAWN_SYMPTOMS, symptomPose, withSymptom } from '../src/lib/draw/symptoms.ts';
import { DRAWN, potFor, recipeFor } from '../src/lib/draw/species.ts';
import { FRONT_ROW, TRIOS } from '../src/lib/search/frontRow.ts';

// Shapes get a new id in every drawing, so that several drawings fit on one page.
const withoutIds = (svg: string) => svg.replaceAll(/(id="|href="#|url\(#)[^")]+/g, '$1');

describe('plant drawings', () => {
  it.each([0, 1])('draws every recipe at droop %i with real numbers', (droop) => {
    const broken = DRAWN.filter((name) => /NaN|undefined|Infinity/.test(drawPlant(recipeFor(name), { droop, ...potFor(name) })));
    expect(broken).toEqual([]);
  });

  it('has a whole drawing with every symptom', () => {
    const broken = DRAWN.flatMap((name) => DRAWN_SYMPTOMS.filter((symptom) =>
      /NaN|undefined|Infinity/i.test(drawPlant(withSymptom(recipeFor(name), symptom), symptomPose(symptom)))).map((symptom) => `${name}: ${symptom}`));
    expect(broken).toEqual([]);
  });

  it('is the same drawing every time, and another one when the plant droops', () => {
    const recipe = recipeFor('Monstera deliciosa');
    const upright = withoutIds(drawPlant(recipe));
    expect(withoutIds(drawPlant(recipe))).toBe(upright);
    expect(withoutIds(drawPlant(recipe, { droop: 0.6 }))).not.toBe(upright);
  });

  it('borrows the drawing of a relative, or else a leafy plant', () => {
    expect(DRAWN).not.toContain('Monstera obliqua');
    expect(recipeFor('Monstera obliqua')).toEqual(recipeFor(DRAWN.find((name) => name.startsWith('Monstera '))!));
    expect(drawPlant(recipeFor('Planta incognita'))).toContain('<path');
  });

  it('keeps the spots that facts point at inside the drawing', () => {
    for (const name of DRAWN) {
      for (const { x, y } of Object.values(plantSpots(recipeFor(name)))) {
        expect(x, name).toBeGreaterThanOrEqual(0);
        expect(x, name).toBeLessThanOrEqual(300);
        expect(y, name).toBeGreaterThanOrEqual(0);
        expect(y, name).toBeLessThanOrEqual(400);
      }
    }
  });

  it('has its own drawing for every plant the start page opens with', () => {
    expect([...FRONT_ROW, ...TRIOS.flat()].filter((name) => !DRAWN.includes(name))).toEqual([]);
  });
});

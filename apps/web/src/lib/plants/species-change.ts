// Another species for a plant of your own, when the first turned out wrong (rules: shared/user-db/README.md, Another species;
// the same results in every app: shared/conformance/watering, `species_change`).
import type { CareProfile } from '../plantdb/query.ts';
import { suggestInterval } from '../pwa/reminders.ts';
import type { PlantLook, PlantRow, ReminderKind, ReminderRow } from '../userdb/repo.ts';
import { suggestRhythm } from './watering.ts';

type Profile = Pick<CareProfile, 'water_need' | 'fertilize_weeks' | 'repot_interval_months'>;
type Where = Pick<PlantLook, 'light' | 'heightCm' | 'potDiameterCm'>;

const suggestion = (kind: ReminderKind, care: Profile | undefined, look: Where): number | null =>
  kind === 'water' && care ? suggestRhythm(care, look).days : suggestInterval(kind, care);

/** The days of each reminder once the plant is of another species: a suggestion follows the species, a choice of the user stays. */
export function intervalsAfter(
  was: { plant: Pick<PlantRow, 'waterIntervalDays'> & { look: Where }; care: Profile | undefined; reminders: readonly Pick<ReminderRow, 'kind' | 'intervalDays'>[] },
  care: Profile | undefined,
  look: Where
): Partial<Record<ReminderKind, number>> {
  return Object.fromEntries(was.reminders.map(({ kind, intervalDays }) => {
    const chosen = intervalDays !== suggestion(kind, was.care, was.plant.look) || (kind === 'water' && was.plant.waterIntervalDays !== null);
    return [kind, chosen ? intervalDays : (suggestion(kind, care, look) ?? intervalDays)];
  }));
}

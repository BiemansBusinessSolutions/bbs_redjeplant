<script lang="ts">
  // The plant with the symptom that is asked about. Decoration next to its words, so hidden from assistive technology.
  import { drawPlant } from '#lib/draw/plant.ts';
  import { swingsAlong } from '#lib/draw/scroll.ts';
  import { lookOptions, recipeFor } from '#lib/draw/species.ts';
  import { symptomPose, withSymptom, type DrawnSymptom } from '#lib/draw/symptoms.ts';
  import type { PlantLook } from '#lib/userdb/repo.ts';

  interface Props { species: string; seed?: string | undefined; look?: PlantLook | null | undefined; symptom?: DrawnSymptom | undefined }
  let { species, seed = species, look = null, symptom }: Props = $props();

  // Only markup made by drawPlant: no name or other input ends up in it.
  const markup = $derived.by(() => {
    const recipe = recipeFor(look?.drawing ?? species);
    const { pot, potShape } = lookOptions(seed, look);
    return drawPlant(symptom ? withSymptom(recipe, symptom) : recipe, { pot: pot!, potShape: potShape!, ...(symptom && symptomPose(symptom)) });
  });
</script>

<svg viewBox="0 0 300 400" aria-hidden="true" {@attach swingsAlong}>{@html markup}</svg>

<style>
  svg { display: block; width: 100%; aspect-ratio: 3 / 4; overflow: visible; }
</style>

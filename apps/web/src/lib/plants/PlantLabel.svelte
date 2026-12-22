<script lang="ts">
  // A species as a plant label: photo, name, and the three things people look for on one (water, light, pets).
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import type { SpeciesHit } from '#lib/plantdb/query.ts';
  import SpeciesThumb from '#lib/plants/SpeciesThumb.svelte';
  import Pictogram from '#lib/ui/Pictogram.svelte';

  let { hit, eager = false }: { hit: SpeciesHit; eager?: boolean } = $props();
  const t = $derived(i18n.t);
  const alsoKnown = $derived(hit.matchedName !== hit.primaryName && hit.matchedName !== hit.scientificName);
</script>

<a class="label" href="/species/{hit.id}">
  <SpeciesThumb src={hit.thumb} {eager} />
  <span class="text">
    <strong>{hit.primaryName}</strong>
    <em>{hit.scientificName}</em>
    {#if alsoKnown}<span class="also">{t('search.also_known', { name: hit.matchedName })}</span>{/if}
  </span>
  {#if hit.care}
    <span class="facts">
      <Pictogram kind="water" level={hit.care.water_need} size={21} /><span class="sr-only">{t(`water_need.${hit.care.water_need}`)},</span>
      <Pictogram kind="light" level={hit.care.light} size={23} /><span class="sr-only">{t(`light.${hit.care.light}`)},</span>
      <span class="pets {hit.care.toxicity_pets}"><Pictogram kind="pets" level={hit.care.toxicity_pets} size={23} /></span>
      <span class="sr-only">{t(`species.toxic_to_pets.${hit.care.toxicity_pets}`)}</span>
    </span>
  {/if}
</a>

<style>
  .label {
    position: relative; display: flex; flex-direction: column; height: 100%; overflow: hidden; border-radius: var(--rjp-radius-sm);
    background: var(--surface); color: var(--text); text-decoration: none;
  }
  .text { flex: 1; display: flex; flex-direction: column; padding: 12px 12px 10px; }
  strong { font-family: var(--display); font-weight: 800; font-size: 1.6rem; line-height: 0.98; overflow-wrap: break-word; hyphens: auto; }
  .label:hover strong { text-decoration: underline; text-decoration-thickness: 2px; text-underline-offset: 3px; }
  em { margin-top: 4px; color: var(--muted); font-size: 0.88rem; line-height: 1.25; }
  .also { color: var(--muted); font-size: 0.88rem; line-height: 1.25; }
  .facts { display: flex; align-items: center; justify-content: space-between; margin: 0 12px; padding: 9px 0; border-top: 1px solid var(--line); color: var(--primary); }
  .pets.mild, .pets.toxic { color: var(--warning); }
  .pets.unknown { color: var(--muted); }
</style>

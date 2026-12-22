<script lang="ts" module>
  import facts from '../../../../../shared/icons/facts.json';

  export type FactIconName = keyof typeof facts.icons;
  const colours: Record<string, string> = facts.colors;
</script>

<script lang="ts">
  // A coloured disc for light, water or toxicity (shared/icons/README.md). Always next to words, so hidden from
  // assistive technology.
  let { name }: { name: FactIconName } = $props();
</script>

<svg viewBox={facts.viewBox} aria-hidden="true">
  {#each facts.icons[name] as path, i (i)}<path d={path.d} fill={colours[path.fill]} />{/each}
</svg>

<style>
  svg { flex: none; width: var(--fact-icon, 28px); height: var(--fact-icon, 28px); }
</style>

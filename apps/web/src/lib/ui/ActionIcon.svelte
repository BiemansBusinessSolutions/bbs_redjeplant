<script lang="ts" module>
  import actions from '../../../../../shared/icons/actions.json';

  export type ActionIconName = keyof typeof actions.icons;
</script>

<script lang="ts">
  // A line icon for something you can press (shared/icons/README.md). Hidden from assistive technology: the button has the name.
  let { name, size = 26 }: { name: ActionIconName; size?: number } = $props();
</script>

<svg viewBox={actions.viewBox} width={size} height={size} stroke-width={actions.strokeWidth} aria-hidden="true">
  {#each actions.icons[name] as d (d)}<path {d} />{/each}
</svg>

<style>
  svg { flex: none; fill: none; stroke: currentColor; stroke-linecap: round; stroke-linejoin: round; }
</style>

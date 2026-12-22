<script lang="ts" module>
  export type Pictogram = 'water' | 'light' | 'pets' | 'children';
</script>

<script lang="ts">
  // The solid pictograms of a plant label. They always stand next to text (or a sr-only text), so they are
  // hidden from assistive technology.
  //   water: low | medium | high -> one to three full drops
  //   light: full_sun | bright_indirect | partial_shade | shade
  //   pets, children: none | mild | toxic | unknown -> struck through when toxic, a question mark when unknown
  let { kind, level, size = 28 }: { kind: Pictogram; level: string; size?: number } = $props();

  const drops = $derived(level === 'high' ? 3 : level === 'medium' ? 2 : 1);
  const toxic = $derived(level === 'mild' || level === 'toxic');
  const DROP = 'M7 1.5C7 1.5 1.5 8.2 1.5 12.5a5.5 5.5 0 0 0 11 0C12.5 8.2 7 1.5 7 1.5Z';
  const RAYS = [0, 45, 90, 135, 180, 225, 270, 315];
</script>

{#if kind === 'water'}
  <svg viewBox="0 0 46 20" height={size * 0.8} width={size * 1.84} aria-hidden="true">
    {#each [0, 1, 2] as i (i)}
      <path d={DROP} transform="translate({i * 16} 0)" fill="currentColor" opacity={i < drops ? 1 : 0.2} />
    {/each}
  </svg>
{:else if kind === 'light'}
  <svg viewBox="0 0 24 24" width={size} height={size} aria-hidden="true">
    {#if level === 'shade'}
      <circle cx="12" cy="12" r="6" fill="none" stroke="currentColor" stroke-width="2.2" />
      <path d="M12 6a6 6 0 0 1 0 12Z" fill="currentColor" />
    {:else}
      {#each RAYS as angle (angle)}
        {#if level !== 'partial_shade' || angle >= 180 || angle === 0}
          <path d="M12 1v3.6" transform="rotate({angle} 12 12)" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" />
        {/if}
      {/each}
      {#if level === 'full_sun'}<circle cx="12" cy="12" r="5.4" fill="currentColor" />
      {:else}
        <circle cx="12" cy="12" r="4.6" fill="none" stroke="currentColor" stroke-width="2" />
        {#if level === 'partial_shade'}<path d="M12 7.4a4.6 4.6 0 0 0 0 9.2Z" fill="currentColor" />{/if}
      {/if}
    {/if}
  </svg>
{:else}
  <svg viewBox="0 0 24 24" width={size} height={size} aria-hidden="true">
    <g fill="currentColor" opacity={level === 'unknown' ? 0.35 : 1}>
      {#if kind === 'pets'}
        <ellipse cx="5" cy="11" rx="2.2" ry="2.9" transform="rotate(-20 5 11)" />
        <ellipse cx="9.2" cy="6" rx="2.3" ry="3.2" transform="rotate(-6 9.2 6)" />
        <ellipse cx="14.8" cy="6" rx="2.3" ry="3.2" transform="rotate(6 14.8 6)" />
        <ellipse cx="19" cy="11" rx="2.2" ry="2.9" transform="rotate(20 19 11)" />
        <path d="M12 11c3 0 6.2 4 6.2 7 0 2-1.5 3-3.2 3-1.2 0-2-.5-3-.5s-1.8.5-3 .5c-1.7 0-3.2-1-3.2-3 0-3 3.2-7 6.2-7Z" />
      {:else}
        <circle cx="12" cy="5.5" r="4" />
        <path d="M5 13.5c0-1.9 1.5-3 3.3-3h7.4c1.8 0 3.3 1.1 3.3 3 0 1.2-.8 2-1.9 2H16V22h-3v-3.5h-2V22H8v-6.5H6.9c-1.1 0-1.9-.8-1.9-2Z" />
      {/if}
    </g>
    {#if toxic}
      <path d="M3 3l18 18" stroke="var(--surface)" stroke-width="6" />
      <path d="M3 3l18 18" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" />
    {:else if level === 'unknown'}
      <text x="12" y="19" text-anchor="middle" font-size="19" font-weight="800" fill="currentColor">?</text>
    {/if}
  </svg>
{/if}

<style>
  svg { display: block; flex: none; }
</style>

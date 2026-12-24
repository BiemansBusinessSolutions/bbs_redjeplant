<script lang="ts">
  // The names of a plant code, each with a plant, on shelves.
  import { X } from '@lucide/svelte';
  import Plant from '#lib/draw/Plant.svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';

  interface Props {
    names: readonly string[];
    /** Shows this many places; those without a name are empty. */
    places?: number;
    /** With it, a tap on a plant takes it away. */
    onremove?: (index: number) => void;
  }
  let { names, places = names.length, onremove }: Props = $props();
</script>

<ol aria-label={i18n.t('sync.code_label')}>
  {#each { length: places }, i}
    {const name = $derived(names[i])}
    <li class={{ empty: !name }} aria-hidden={name ? undefined : 'true'}>
      <span class="plant">{#if name}{#key name}<Plant species={name} seed="{name}{i}" grow />{/key}{/if}</span>
      {#if name && onremove}
        <button type="button" onclick={() => onremove(i)} aria-label={i18n.t('sync.join_remove', { name })}>
          <span class="name"><b>{i + 1}</b> {name}</span><X size={16} aria-hidden="true" />
        </button>
      {:else}
        <span class="name"><b>{i + 1}</b> {name ?? ''}</span>
      {/if}
    </li>
  {/each}
</ol>

<style>
  ol { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: repeat(3, 1fr); overflow: clip; border-radius: var(--rjp-radius-lg); background: var(--shelf); color: var(--on-shelf); }
  li { min-width: 0; display: flex; flex-direction: column; }
  .plant { display: flex; align-items: flex-end; justify-content: center; aspect-ratio: 1.02; background: linear-gradient(to top, var(--stage-floor) 14%, var(--stage) 0); }
  .plant :global(svg) { width: 72%; margin-bottom: -2%; }
  .name, button { min-height: 40px; font-size: 0.86rem; line-height: 1.2; overflow-wrap: anywhere; }
  .name { display: block; padding: 9px 6px; text-align: center; user-select: text; }
  .name b { opacity: 0.75; font-weight: 600; }
  button { display: flex; align-items: center; justify-content: center; min-height: var(--tap); padding: 0 6px; border: 0; background: none; color: inherit; font: inherit; cursor: pointer; }
  button .name { min-height: 0; }
  button :global(svg) { flex: none; }
  button:focus-visible { outline-color: var(--accent); outline-offset: -4px; }
  .empty .plant { opacity: 0.55; }
  @media (min-width: 620px) {
    ol { grid-template-columns: repeat(6, 1fr); }
    .name { font-size: 0.92rem; }
  }
</style>

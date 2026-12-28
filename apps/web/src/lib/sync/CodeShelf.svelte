<script lang="ts">
  // The names of a plant code, each with a plant, on shelves. A name stays on one line: they are copied by hand.
  import { X } from '@lucide/svelte';
  import Plant from '#lib/draw/Plant.svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';

  interface Props {
    names: readonly string[];
    /** Shows this many places; those without a name are empty. */
    places?: number;
    /** With it, a tap on a plant takes it away. */
    onremove?: (index: number) => void;
    label?: string;
    /** The two plants with which somebody compares two screens: no numbers. */
    pair?: boolean;
  }
  let { names, places = names.length, onremove, label, pair = false }: Props = $props();
</script>

<ol class={{ pair }} aria-label={label ?? i18n.t('sync.code_label')}>
  {#each { length: places }, i}
    {const name = $derived(names[i])}
    <li aria-hidden={name ? undefined : 'true'}>
      <span class="plant">{#if name}{#key name}<Plant species={name} seed="{name}{i}" grow />{/key}{/if}</span>
      <span class="name">{#if !pair}<b>{i + 1}</b> {/if}<span>{name ?? ''}</span></span>
      {#if name && onremove}
        <button type="button" onclick={() => onremove(i)} aria-label={i18n.t('sync.join_remove', { name })}><X size={18} aria-hidden="true" /></button>
      {/if}
    </li>
  {/each}
</ol>

<style>
  ol { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: repeat(3, 1fr); overflow: clip; border-radius: var(--rjp-radius-lg); background: var(--shelf); color: var(--on-shelf); }
  ol.pair { grid-template-columns: repeat(2, 1fr); }
  li { position: relative; min-width: 0; display: flex; flex-direction: column; container-type: inline-size; }
  .plant { display: flex; align-items: flex-end; justify-content: center; aspect-ratio: 1.02; background: linear-gradient(to top, var(--stage-floor) 14%, var(--stage) 0); }
  .plant :global(svg) { width: 72%; margin-bottom: -2%; }
  /* The longest name has 10 letters, and fits on a narrow phone too. */
  .name { display: grid; justify-items: center; align-content: center; min-height: 56px; padding: 6px 2px 8px; font-size: min(1rem, 14.5cqi); line-height: 1.25; white-space: nowrap; user-select: text; }
  .pair .name { min-height: 44px; }
  .name b { font-size: 0.8rem; font-weight: 600; opacity: 0.75; }
  button { position: absolute; inset: 0; display: flex; align-items: flex-start; justify-content: flex-end; padding: 6px; border: 0; background: none; color: var(--text); cursor: pointer; }
  button:focus-visible { outline-color: var(--accent); outline-offset: -4px; }
  @media (min-width: 620px) { ol { grid-template-columns: repeat(6, 1fr); } }
</style>

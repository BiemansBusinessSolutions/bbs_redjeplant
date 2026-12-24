<script lang="ts">
  // The whole drawing: a can pours into a pipe, and every branch waters a plant that stands for a cost. `p` says how
  // far the story is. Decoration next to the texts, so hidden from assistive technology.
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import Can from './Can.svelte';
  import Pot from './Pot.svelte';
  import { BRANCH, branch, camera, coin, COSTS, depth, droop, FLOOR, OWN, PIPE, pour, tilt, type Route, type Step } from './story.ts';

  interface Props { p: number; route: Route; onpick: (step: Step) => void }
  let { p, route, onpick }: Props = $props();
  const t = $derived(i18n.t);

  // The drawing fills the stage; what it is about lands in the part that the texts leave free.
  let width = $state(0);
  let height = $state(0);
  let free = $state<HTMLElement>();
  const spot = $derived.by(() => {
    if (!free || !width || !height) return undefined;
    return { x: free.offsetLeft, y: free.offsetTop, w: free.offsetWidth, h: free.offsetHeight };
  });
  const view = $derived(spot && camera(p, spot.w, spot.h));
  /** The floor runs on behind the texts, so it is not part of the drawing itself. */
  const floor = $derived(spot && view && Math.max(0, height - (spot.y + spot.h / 2 + (FLOOR - 26 - view.y) * view.scale)));
  const move = $derived.by(() => {
    if (!spot || !view) return undefined;
    const c = view;
    return `translate(${spot.x + spot.w / 2} ${spot.y + spot.h / 2})scale(${c.scale})translate(${-c.x} ${-c.y})`;
  });

  const rest = $derived(branch('rest', p));
  const DROPS = [0, 1, 2];
  /** Drops fall while you scroll, and stand still when you do. */
  const fall = (i: number) => (p * 5 + i / 3) % 1;
</script>

{#snippet drip(x: number, y: number, on: boolean)}
  {#if on}
    {#each DROPS as i (i)}
      <path class="water-fill" d="M0 -13C5 -4 9 0 9 5A9 9 0 0 1 -9 5C-9 0 -5 -4 0 -13z"
        transform="translate({x + (i - 1) * 24} {y + 22 + fall(i) * 74})" opacity={Math.min(1, (1 - fall(i)) * 3)} />
    {/each}
  {/if}
{/snippet}
{#snippet rose(x: number, y: number)}
  <path class="pipe-fill" d="M{x - 14} {y - 14}H{x + 14}L{x + 42} {y + 8}H{x - 42}z" stroke-linejoin="round" />
{/snippet}

<div class="scene" aria-hidden="true" bind:clientWidth={width} bind:clientHeight={height}>
  <div class="free" bind:this={free}></div>
  <div class="floor" style:height="{floor ?? 0}px"></div>
  <svg>
    {#if move}
      <g transform={move}>
        <!-- The pipes, empty. -->
        <path class="pipe" d="M{PIPE.x} {PIPE.top - 20}V{PIPE.bottom}M{PIPE.x - PIPE.reach} {PIPE.bottom + 20}V{PIPE.bottom}H{PIPE.x + PIPE.reach}V{PIPE.bottom + 20}" />
        {#each COSTS as c (c.step)}
          <path class="pipe" d="M{PIPE.x} {c.shelf - BRANCH}H{c.x}V{c.shelf - BRANCH + 20}" />
        {/each}
        <!-- What runs through them. -->
        {#if p > 1.38}<path class="water" d="M{PIPE.x} {PIPE.top - 20}V{depth(p)}" />{/if}
        {#each COSTS as c (c.step)}
          {#if branch(c.step, p) > 0}<path class="water" d="M{PIPE.x} {c.shelf - BRANCH}H{PIPE.x + (c.x - PIPE.x) * branch(c.step, p)}" />{/if}
        {/each}
        {#if rest > 0}<path class="water" d="M{PIPE.x - PIPE.reach * rest} {PIPE.bottom}H{PIPE.x + PIPE.reach * rest}" />{/if}

        {#if pour(p) > 0}<path class="water" d="M517 236Q524 250 522 {250 + 110 * pour(p)}" />{/if}
        <path class="pipe-fill" d="M425 332H605L536 408H484z" stroke-linejoin="round" />
        <!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions (the row of steps does the same, with a keyboard too) -->
        <g class="pick" onclick={() => onpick('in')}><Can coin={coin(p)} tilt={tilt(p)} /></g>

        {#each COSTS as c (c.step)}
          <!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions -->
          <g class="pick" onclick={() => onpick(c.step)}>
            <rect x={c.x - 170} y={c.shelf - BRANCH + 30} width="340" height={BRANCH + 50} fill="transparent" />
            {@render rose(c.x, c.shelf - BRANCH + 24)}
            {@render drip(c.x, c.shelf - BRANCH + 24, branch(c.step, p) === 1)}
            <Pot species={c.species} x={c.x} y={c.shelf} look={{ pot: c.pot, potShape: c.potShape }} droop={droop(c.step, p)}
              symbol={c.step === 'pay' ? route : (c.step as 'vat' | 'hosting' | 'ai' | 'books')} ink={c.ink} />
            <rect x={c.x - 150} y={c.shelf} width="300" height="13" rx="6.5" fill="currentColor" />
            <text x={c.x} y={c.shelf + 58} text-anchor="middle">{t(`costs.label.${c.step === 'pay' ? route : c.step}`)}</text>
          </g>
        {/each}

        <!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions -->
        <g class="pick" onclick={() => onpick('rest')}>
          <rect x="200" y={PIPE.bottom} width="600" height="400" fill="transparent" />
          {#each OWN as o (o.x)}
            {@render rose(o.x, PIPE.bottom + 24)}
            {@render drip(o.x, PIPE.bottom + 24, rest === 1)}
            <Pot species={o.species} x={o.x} y={FLOOR} look={{ pot: o.pot, potShape: o.potShape, decoration: o.decoration }} droop={droop('rest', p)} />
          {/each}
          <text x={PIPE.x} y={FLOOR + 80} text-anchor="middle">{t('costs.label.rest')}</text>
        </g>
      </g>
    {/if}
  </svg>
</div>

<style>
  .scene { position: absolute; inset: 0; --water: #3D6BFF; --pipe: color-mix(in srgb, var(--text) 26%, var(--bg)); }
  svg { position: relative; display: block; width: 100%; height: 100%; }
  /* Below 900 px the texts are under the drawing, from there on beside it. */
  .free { position: absolute; inset: 14px var(--gutter) calc(var(--words) + 8px); }
  .pipe { fill: none; stroke: var(--pipe); stroke-width: 36; stroke-linejoin: round; }
  .pipe-fill { fill: var(--pipe); stroke: var(--pipe); stroke-width: 8; }
  .water { fill: none; stroke: var(--water); stroke-width: 18; stroke-linecap: round; }
  .water-fill { fill: var(--water); }
  .floor { position: absolute; inset: auto 0 0; background: var(--floor); }
  text { fill: var(--text); font-size: 54px; font-weight: 800; letter-spacing: -0.03em; }
  .pick { cursor: pointer; -webkit-tap-highlight-color: transparent; }
  @media (min-width: 900px) {
    .free { inset: 32px max(var(--gutter), calc(50% - var(--page) / 2)) 32px 46%; }
    /* What stands beside the thing in view must not run through the texts. */
    svg { mask-image: linear-gradient(to right, transparent 43%, #000 47%); }
  }
  @media (prefers-color-scheme: dark) { .scene { --water: #8FB0FF; } }
</style>

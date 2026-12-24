<script lang="ts">
  // Where the subscription money goes. Scrolling tells the story while the page itself stands still; with reduced
  // motion, or on a screen too low for the drawing, the same texts are an ordinary page with still drawings.
  // No amounts, shares or company names here: only the kinds of costs. See docs/design/drawn-plants.md.
  import { MediaQuery } from 'svelte/reactivity';
  import Can from '#lib/costs/Can.svelte';
  import Pot from '#lib/costs/Pot.svelte';
  import Scene from '#lib/costs/Scene.svelte';
  import { COSTS, OWN, shown, STEPS, type Route, type Step } from '#lib/costs/story.ts';
  import { i18n } from '#lib/i18n/index.svelte.ts';

  const t = $derived(i18n.t);
  const still = new MediaQuery('(prefers-reduced-motion: reduce), (max-height: 499px)');

  let p = $state(0);
  let route = $state<Route>('store');
  let story = $state<HTMLElement>();
  let stage = $state<HTMLElement>();
  const now = $derived(Math.round(p));

  /** How many pixels of scrolling one step takes. */
  const pace = () => (story!.offsetHeight - stage!.offsetHeight) / (STEPS.length - 1);
  function follow(): void {
    if (!story || !stage) return;
    p = Math.min(STEPS.length - 1, Math.max(0, -story.getBoundingClientRect().top / pace()));
  }
  $effect(() => {
    if (story && stage) follow();
  });

  function goTo(step: Step): void {
    if (!story) return;
    const top = story.getBoundingClientRect().top + window.scrollY + STEPS.indexOf(step) * pace();
    window.scrollTo({ top: Math.ceil(top), behavior: 'smooth' });
  }
</script>

<svelte:head><title>{t('costs.intro.title')} · {t('app.name')}</title></svelte:head>
<svelte:window onscroll={follow} onresize={follow} />

{#snippet words(step: Step)}
  {#if step === 'intro'}<h1>{t('costs.intro.title')}</h1>{:else}<h2>{t(`costs.${step}.title`)}</h2>{/if}
  <p>{t(step === 'pay' ? `costs.pay.${route}` : `costs.${step}.body`)}</p>
  {#if step === 'pay'}
    <div class="routes" role="group" aria-label={t('costs.pay.routes')}>
      {#each ['store', 'provider'] as const as r (r)}
        <button type="button" aria-pressed={route === r} onclick={() => (route = r)}>{t(`costs.pay.route.${r}`)}</button>
      {/each}
    </div>
  {/if}
{/snippet}

{#if still.current}
  <div class="still">
    {#each STEPS as step (step)}
      <section>
        {#each COSTS.filter((c) => c.step === step) as cost (cost.step)}
          <svg viewBox="0 0 180 244" aria-hidden="true">
            <Pot species={cost.species} x={90} y={242} look={{ pot: cost.pot, potShape: cost.potShape }}
              symbol={step === 'pay' ? route : (step as 'vat' | 'hosting' | 'ai' | 'books')} ink={cost.ink} />
          </svg>
        {/each}
        {#if step === 'in'}
          <svg viewBox="150 -90 390 400" aria-hidden="true"><Can /></svg>
        {:else if step === 'rest'}
          <svg viewBox="0 0 180 244" aria-hidden="true">
            <Pot species={OWN[1].species} x={90} y={242} look={{ pot: OWN[1].pot, potShape: OWN[1].potShape, decoration: OWN[1].decoration }} />
          </svg>
        {/if}
        <div class={{ wide: step === 'intro' || step === 'end' }}>{@render words(step)}</div>
      </section>
    {/each}
  </div>
{:else}
  <div class="story bleed" style:--steps={STEPS.length} bind:this={story}>
    <div class="stage" bind:this={stage}>
      <Scene {p} {route} onpick={goTo} />
      <div class="texts">
        {#each STEPS as step, i (step)}
          <!-- Someone who tabs to a button in a text that is out of view is taken there. -->
          <section class={{ away: now !== i }} style:opacity={shown(i, p)} onfocusin={() => now !== i && goTo(step)}>
            {@render words(step)}
            {#if step === 'end'}<p class="muted">{t('costs.end.hint')}</p>{/if}
          </section>
        {/each}
      </div>
      <nav aria-label={t('costs.steps')}>
        {#each STEPS as step, i (step)}
          <button type="button" class={{ past: i <= now }} aria-current={now === i ? 'step' : undefined} aria-label={t(`costs.${step}.title`)} onclick={() => goTo(step)}></button>
        {/each}
      </nav>
    </div>
  </div>
{/if}

<style>
  .story { --words: calc(292px + env(safe-area-inset-bottom)); height: calc((var(--steps) - 1) * 85svh + 100svh); }
  .stage { position: sticky; top: 0; height: 100svh; margin-inline: calc(-1 * max(var(--gutter), 50vw - var(--page) / 2)); overflow: clip; }
  .texts { position: absolute; inset: calc(100% - var(--words)) var(--gutter) auto; pointer-events: none; }
  .texts section { position: absolute; inset: 0 0 auto; max-width: 30em; }
  .texts section:not(.away) { pointer-events: auto; }
  .texts::before { content: ''; position: absolute; inset: -8px calc(-1 * var(--gutter)) auto; height: calc(var(--words) + 8px); background: var(--bg); }
  h1 { font-size: clamp(2.3rem, 1.6rem + 3vw, 4.2rem); margin-bottom: 12px; }
  h2 { font-size: clamp(1.8rem, 1.4rem + 1.9vw, 3.2rem); margin-bottom: 12px; }
  p { margin: 0; font-size: 1.05rem; }
  p + p { margin-top: 8px; }
  .routes { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 14px; }
  .routes button {
    min-height: var(--tap); padding: 0 16px; border: 2px solid var(--control); border-radius: var(--rjp-radius-md);
    background: none; color: var(--text); font: inherit; font-weight: 600; cursor: pointer;
  }
  .routes button[aria-pressed='true'] { border-color: var(--primary); background: var(--primary); color: var(--on-primary); }
  /* The steps, as a pipe that fills up. */
  nav { position: absolute; inset: auto var(--gutter) calc(66px + env(safe-area-inset-bottom)); display: flex; }
  nav button { flex: 1; height: 32px; padding: 0; border: 0; background: none; cursor: pointer; display: grid; align-items: center; }
  nav button::before { content: ''; height: 8px; background: var(--control); opacity: 0.35; }
  nav button.past::before { background: var(--text); opacity: 1; }
  nav button:first-child::before { border-radius: 4px 0 0 4px; }
  nav button:last-child::before { border-radius: 0 4px 4px 0; }
  @media (min-width: 760px) { .story { --words: 250px; } nav { bottom: 16px; } }
  @media (min-width: 900px) {
    .texts { inset: 0 auto 0 max(var(--gutter), calc(50% - var(--page) / 2)); width: min(36%, 430px); }
    .texts::before { display: none; }
    .texts section { inset: 50% 0 auto; translate: 0 -50%; }
    p { font-size: 1.25rem; }
    nav { inset: auto auto 28px max(var(--gutter), calc(50% - var(--page) / 2)); width: min(36%, 430px); }
  }

  .still { display: grid; gap: 40px; max-width: 760px; }
  .still section { display: grid; grid-template-columns: clamp(92px, 26%, 180px) minmax(0, 1fr); gap: 24px; align-items: center; }
  .still svg { width: 100%; height: auto; overflow: visible; }
  .still .wide { grid-column: 1 / -1; }
</style>

<script lang="ts">
  // The name, with the mascot in front of it. On the plant guide the mascot starts out big (mascot.svelte.ts).
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { between, mascot, shrunk, type Box } from './mascot.svelte.ts';
  import picture from './mascot.svg';

  let spot: HTMLElement;
  /** Undefined when it stands in the header, on a page without a big place for it. */
  let at = $state.raw<Box>();

  $effect(() => {
    const place = mascot.place;
    if (!place) return;
    const still = matchMedia('(prefers-reduced-motion: reduce)');
    let frame = 0;
    const put = () => {
      frame = 0;
      const small = spot.getBoundingClientRect();
      const big = place.getBoundingClientRect();
      const p = shrunk(scrollY, big.bottom + scrollY - small.bottom);
      at = between(big, small, still.matches ? Math.round(p) : p);
    };
    const soon = () => (frame ||= requestAnimationFrame(put));
    put();
    const observer = new ResizeObserver(soon);
    // Its place moves when something around it grows, such as the names below the search field.
    for (let el = place.parentElement; el; el = el.parentElement) observer.observe(el);
    addEventListener('scroll', soon, { passive: true });
    addEventListener('resize', soon);
    return () => {
      cancelAnimationFrame(frame);
      observer.disconnect();
      removeEventListener('scroll', soon);
      removeEventListener('resize', soon);
      at = undefined;
    };
  });
</script>

<a href="/" aria-label={i18n.t('nav.home')}>
  <span class="spot" bind:this={spot}><img src={picture} alt="" class={{ tied: at }} style:left={at && `${at.left}px`} style:top={at && `${at.top}px`} style:width={at && `${at.width}px`} /></span>{i18n.t('app.name')}
</a>

<style>
  a { --small: 54px; display: inline-flex; align-items: center; gap: 10px; min-height: var(--tap); color: var(--text); font-size: 1.4rem; font-weight: 800; letter-spacing: -0.03em; text-decoration: none; }
  /* It is taller than the bar: the lifebuoy hangs over the edge. */
  .spot { position: relative; top: 4px; flex: none; align-self: flex-start; width: var(--small); height: 0; }
  img {
    position: absolute; top: 0; left: 0; width: var(--small); max-width: none; height: auto; aspect-ratio: 50 / 56;
    filter: drop-shadow(0 3px 3px rgb(0 0 0 / 0.2)); pointer-events: none; transition: 360ms cubic-bezier(0.2, 1, 0.4, 1); transition-property: left, top, width;
  }
  .tied { transition: none; }
  @media (min-width: 760px) { a { --small: 68px; gap: 14px; font-size: 1.6rem; } }
</style>

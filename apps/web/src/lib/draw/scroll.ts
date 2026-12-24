// Lets the legs of every plant on the screen swing with the scrolling of the page.
import { swings } from './swing.ts';

const pairs = swings();
/** The drawings on the screen, with the pair they follow. */
const seen = new Map<Element, number>();
let observer: IntersectionObserver | undefined;
let count = 0;
const numbers = new WeakMap<Element, number>();

let frame = 0;
let last = 0;
let place = 0;
let speed = 0;

function onScroll(): void {
  if (frame || !seen.size) return;
  last = performance.now();
  frame = requestAnimationFrame(tick);
}

function tick(now: number): void {
  const seconds = Math.min(0.05, Math.max(0.001, (now - last) / 1000));
  const moved = scrollY - place;
  last = now;
  place = scrollY;
  // Another page, or a jump to a heading, is not scrolling.
  const wanted = Math.abs(moved) > innerHeight ? 0 : moved / seconds;
  speed += (wanted - speed) * Math.min(1, seconds * 24);
  for (const pair of pairs) pair.step(speed, seconds);
  for (const [svg, i] of seen) {
    if (svg.classList.contains('acting')) continue;
    const pose = pairs[i]!.legs;
    svg.querySelectorAll('.thigh').forEach((thigh, side) => {
      thigh.setAttribute('transform', `rotate(${pose[side]![0].toFixed(1)})`);
      thigh.lastElementChild!.setAttribute('transform', `translate(0 14)rotate(${pose[side]![1].toFixed(1)})`);
    });
  }
  frame = Math.abs(speed) < 2 && pairs.every((pair) => pair.still) ? 0 : requestAnimationFrame(tick);
}

/** For `{@attach}` on the svg of a plant. */
export function swingsAlong(svg: Element): (() => void) | undefined {
  if (matchMedia('(prefers-reduced-motion: reduce)').matches) return;
  if (!observer) {
    observer = new IntersectionObserver((entries) => {
      for (const { target, isIntersecting } of entries) {
        if (isIntersecting) seen.set(target, numbers.get(target)!);
        else seen.delete(target);
      }
    }, { rootMargin: '80px 0px' });
    place = scrollY;
    addEventListener('scroll', onScroll, { passive: true });
  }
  numbers.set(svg, count++ % pairs.length);
  observer.observe(svg);
  return () => {
    observer!.unobserve(svg);
    seen.delete(svg);
  };
}

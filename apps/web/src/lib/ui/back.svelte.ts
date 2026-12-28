// The Back button of a screen that people reach from more than one place, such as the plant guide's page of a plant.
import { i18n } from '#lib/i18n/index.svelte.ts';

/** How many steps the browser's Back can take without leaving the app. A reload starts at 0 again. */
let steps = $state(0);

/** For afterNavigate in the layout. */
export function countSteps(navigation: { type: string; delta?: number }): void {
  if (navigation.type === 'popstate') steps = Math.max(0, steps + (navigation.delta ?? -1));
  else if (navigation.type !== 'enter') steps += 1;
}

/** The previous screen exactly as it was; without one (a link from outside, a reload) the screen at `href`, named `label`. */
export function backTo(href: string, label: string): { href: string; label: string; onclick: (event: MouseEvent) => void } {
  return {
    href,
    label: steps > 0 ? i18n.t('check.previous') : label,
    onclick(event) {
      if (steps === 0 || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
      event.preventDefault();
      history.back();
    }
  };
}

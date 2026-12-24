// Shows what was just done for a plant, once, frame by frame.
import { ACTS, type Act } from './life.ts';

export interface Done { kind: Act }

const quiet = typeof matchMedia !== 'undefined' && matchMedia('(prefers-reduced-motion: reduce)').matches;

export class Playing {
  /** What is going on, and for how many milliseconds already. */
  now = $state.raw<{ kind: Act; ms: number } | undefined>(undefined);

  /** Plays every new object that `done` gives; when it gives none, it stops. */
  constructor(done: () => Done | undefined, { begin, end }: { begin?: (kind: Act | undefined) => void; end?: (kind: Act) => void } = {}) {
    $effect(() => {
      const kind = done()?.kind;
      begin?.(kind);
      if (!kind || quiet) return;
      let start: number | undefined;
      const tick = (time: number) => {
        const ms = time - (start ??= time);
        if (ms >= ACTS[kind]) {
          this.now = undefined;
          end?.(kind);
          return;
        }
        this.now = { kind, ms };
        frame = requestAnimationFrame(tick);
      };
      let frame = requestAnimationFrame(tick);
      return () => {
        cancelAnimationFrame(frame);
        this.now = undefined;
      };
    });
  }
}

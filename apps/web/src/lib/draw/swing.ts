// The legs of the plants swing along when somebody scrolls, like those of children on a swing.
import { REST, type Leg } from './life.ts';

const clamp = (v: number, low: number, high: number) => Math.min(high, Math.max(low, v));

/** One pair of legs on springs. */
export class Swing {
  readonly #pace: number;
  readonly #side: number;
  /** How far the legs are apart and how far they both hang to one side, in degrees, and how fast that changes. */
  #open = 0;
  #opening = 0;
  #aside = 0;
  #going = 0;

  /** `pace` is how fast they swing; `side` is 1 or -1: which way they go first. */
  constructor(pace: number, side: number) {
    this.#pace = pace;
    this.#side = side;
  }

  /** `speed`: how fast the page goes up, in points per second. When it comes down the legs fly up. */
  step(speed: number, seconds: number): void {
    const open = speed < 0 ? Math.min(80, -speed / 22) : Math.min(34, speed / 50);
    const aside = this.#side * clamp(speed / 45, -40, 40);
    const [k, brake] = [this.#pace * this.#pace, 0.26 * this.#pace];
    for (let left = seconds; left > 0; left -= 1 / 120) {
      const dt = Math.min(left, 1 / 120);
      this.#opening += (k * (open - this.#open) - brake * this.#opening) * dt;
      this.#open += this.#opening * dt;
      this.#going += (k * (aside - this.#aside) - brake * this.#going) * dt;
      this.#aside += this.#going * dt;
    }
  }

  get still(): boolean {
    return Math.abs(this.#open) + Math.abs(this.#aside) < 0.4 && Math.abs(this.#opening) + Math.abs(this.#going) < 4;
  }

  get legs(): [Leg, Leg] {
    const open = clamp(this.#open, -22, 112);
    // The feet come after.
    const [shins, both] = [clamp(this.#opening * 0.06, -65, 65), clamp(this.#going * 0.06, -45, 45)];
    return [[REST[0][0] + open + this.#aside, REST[0][1] - shins - both], [REST[1][0] - open + this.#aside, REST[1][1] + shins - both]];
  }
}

/** Not all in step. */
export const swings = () => [new Swing(13, 1), new Swing(15, -1), new Swing(11.5, -1), new Swing(14, 1)];

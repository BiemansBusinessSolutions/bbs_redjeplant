// How the benches were left: how far each row was scrolled and which ones were unfolded. Kept for the session, so
// Back from a plant returns to the same spot on the bench and not to its first label.
class BenchView {
  /** Benches (by light need) that show all their plants instead of one row. */
  unfolded = $state.raw<readonly string[]>([]);
  readonly #scrolled = new Map<string, number>();

  toggle(light: string): void {
    this.unfolded = this.unfolded.includes(light) ? this.unfolded.filter((l) => l !== light) : [...this.unfolded, light];
  }

  /** Attach to a row: restores its position and remembers it from then on. */
  remember(light: string): (row: HTMLElement) => () => void {
    return (row) => {
      row.scrollLeft = this.#scrolled.get(light) ?? 0;
      const save = () => this.#scrolled.set(light, row.scrollLeft);
      row.addEventListener('scroll', save, { passive: true });
      return () => row.removeEventListener('scroll', save);
    };
  }

  /** Other filters mean other plants: start at the front again. */
  reset(): void {
    this.#scrolled.clear();
  }
}

export const benchView = new BenchView();

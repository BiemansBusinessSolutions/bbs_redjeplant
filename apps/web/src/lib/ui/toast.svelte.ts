// The one toast of a screen: shown for a few seconds, replaced by the next.
import type { ToastMessage } from './UndoToast.svelte';

const SHOWN_MS = 8000;

export class Toast {
  message = $state.raw<ToastMessage | undefined>(undefined);
  #timer: ReturnType<typeof setTimeout> | undefined;

  show(message: ToastMessage): void {
    this.message = message;
    clearTimeout(this.#timer);
    this.#timer = setTimeout(() => (this.message = undefined), SHOWN_MS);
  }

  clear(): void {
    clearTimeout(this.#timer);
    this.message = undefined;
  }
}

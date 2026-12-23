// See https://svelte.dev/docs/kit/types#app.d.ts
declare global {
  namespace App {
    interface PageState {
      /** Set when navigating to a plant that was just added. */
      added?: boolean;
      /** The answers given so far in the plant check, each with the node it leads to. */
      check?: { question: string; answer: string; node: number }[];
    }
  }
}
export {};

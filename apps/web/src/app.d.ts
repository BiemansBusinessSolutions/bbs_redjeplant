// See https://svelte.dev/docs/kit/types#app.d.ts
declare global {
  namespace App {
    interface PageState {
      /** Set when navigating to a plant that was just added. */
      added?: boolean;
    }
  }
}
export {};

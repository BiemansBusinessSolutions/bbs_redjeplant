<script lang="ts">
  // Entering a plant code: name by name with suggestions, pasted, or from a link. Connecting needs a tap of its own,
  // because it puts the plants of two devices together.
  import { tick } from 'svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import CodeShelf from './CodeShelf.svelte';
  import LostCode from './LostCode.svelte';
  import { SyncError } from './api.ts';
  import { CODE_LENGTH, codeWords, findPlant, readCode, suggestPlants } from './code.ts';
  import { sync } from './index.svelte.ts';
  import { errorText } from './texts.ts';

  interface Props {
    /** What came with a link. */
    text?: string;
    ondone: () => void;
    oncancel: () => void;
  }
  let { text = '', ondone, oncancel }: Props = $props();

  const t = $derived(i18n.t);
  let names = $state<string[]>([]);
  /** Where the next name goes: at the end, or where one was taken away. */
  let gap = $state<number>();
  let typed = $state('');
  let problem = $state<string>();
  let found = $state.raw<Uint8Array>();
  let busy = $state(false);
  let input = $state<HTMLInputElement>();
  let yes = $state<HTMLButtonElement>();

  const place = $derived(gap ?? names.length);
  const suggestions = $derived(suggestPlants(typed).slice(0, 4));

  // svelte-ignore state_referenced_locally
  if (text) take(codeWords(text));

  function take(words: string[]): void {
    problem = undefined;
    for (const word of words) {
      if (names.length >= CODE_LENGTH) break;
      const name = findPlant(word) ?? (words.length === 1 && suggestions.length === 1 ? suggestions[0] : undefined);
      if (!name) {
        problem = t('sync.join_unknown', { word });
        typed = word;
        return;
      }
      names.splice(place, 0, name);
      gap = undefined;
    }
    typed = '';
    if (names.length === CODE_LENGTH) void look();
  }

  function pick(name: string): void {
    take([name]);
    input?.focus();
  }

  function oninput(): void {
    problem = undefined;
    // A pasted code, or a space after a name.
    const words = codeWords(typed);
    if (words.length > 1 || (words.length === 1 && /[\s,-]$/.test(typed) && findPlant(words[0]!))) take(words);
  }

  function submit(event: SubmitEvent): void {
    event.preventDefault();
    const words = codeWords(typed);
    if (words.length) take(words);
  }

  async function remove(index: number): Promise<void> {
    names.splice(index, 1);
    gap = index;
    found = problem = undefined;
    await tick();
    input?.focus();
  }

  async function look(): Promise<void> {
    const code = readCode(names.join(' '));
    if (!code.ok) {
      problem = t('sync.join_check');
      return;
    }
    busy = true;
    try {
      await sync.find(code.entropy);
      found = code.entropy;
      busy = false;
      await tick();
      yes?.focus();
    } catch (e) {
      problem = e instanceof SyncError && e.code === 'unknown_garden' ? t('sync.join_none') : errorText(t, e);
    } finally {
      busy = false;
    }
  }

  async function join(): Promise<void> {
    if (!found) return;
    busy = true;
    problem = undefined;
    try {
      await sync.join(found);
      ondone();
    } catch (e) {
      problem = errorText(t, e);
    } finally {
      busy = false;
    }
  }

  function clear(): void {
    names = [];
    gap = found = problem = undefined;
    typed = '';
  }
</script>

<h1>{t('sync.join_heading')}</h1>
<div class="stack">
  {#if names.length < CODE_LENGTH}
    <p>{t('sync.join_body')}</p>
    <form onsubmit={submit}>
      <label for="plant-name">{t('sync.join_field', { n: place + 1 })}</label>
      <input id="plant-name" bind:this={input} bind:value={typed} {oninput} autocomplete="off" autocapitalize="words" autocorrect="off" spellcheck="false" enterkeyhint="next" aria-describedby="join-problem" />
      {#if typed && suggestions.length}
        <div class="suggestions">
          {#each suggestions as name (name)}<button type="button" onclick={() => pick(name)}>{name}</button>{/each}
        </div>
      {/if}
    </form>
  {/if}
  <p id="join-problem" class="problem" role="alert">{problem ?? ''}</p>
  {#if busy}<p role="status">{t('sync.looking')}</p>{/if}
  {#if found}<p>{t('sync.join_confirm')}</p>{/if}
  <div class="actions">
    {#if found}<button class="button" type="button" bind:this={yes} disabled={busy} onclick={join}>{t('sync.join_yes')}</button>{/if}
    {#if names.length === CODE_LENGTH && !busy && !found}
      <button class="button" type="button" onclick={look}>{t('pay.try_again')}</button>
      <button class="button secondary" type="button" onclick={clear}>{t('sync.join_clear')}</button>
    {/if}
    <button class="button secondary" type="button" disabled={busy} onclick={oncancel}>{t('sync.cancel')}</button>
  </div>
  <CodeShelf {names} places={CODE_LENGTH} onremove={busy ? undefined : remove} />
  <LostCode />
</div>

<style>
  .stack { display: grid; gap: 14px; }
  .stack p { margin: 0; }
  .problem:empty { display: none; }
  .actions { display: flex; flex-wrap: wrap; gap: var(--rjp-spacing-sm); }
  form { display: grid; gap: 8px; }
  label { font-weight: 700; }
  input { width: 100%; min-height: 56px; padding: 0 16px; border: 2px solid var(--control); border-radius: var(--rjp-radius-md); background: var(--bg); color: var(--text); font: inherit; font-size: 1.2rem; }
  .suggestions { display: flex; flex-wrap: wrap; gap: 8px; }
  .suggestions button { min-height: var(--tap); padding: 0 16px; border: 0; border-radius: var(--rjp-radius-md); background: var(--surface); color: var(--text); font: inherit; font-weight: 600; cursor: pointer; }
  .suggestions button:hover { text-decoration: underline; }
</style>

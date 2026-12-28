<script lang="ts">
  // The flag in the header, and below it every language by its own name.
  import { i18n, LANGUAGES, type Language } from '#lib/i18n/index.svelte.ts';
  import Flag from './Flag.svelte';

  let open = $state(false);
  let box: HTMLElement;
  let button: HTMLButtonElement;
  const label = $derived(`${i18n.t('settings.language')}: ${i18n.t(`lang.${i18n.language}`)}`);

  function choose(language: Language): void {
    i18n.set(language);
    open = false;
    button.focus();
  }

  function onkeydown(event: KeyboardEvent): void {
    if (event.key !== 'Escape' || !open) return;
    open = false;
    button.focus();
  }
</script>

<svelte:window onpointerdown={(e) => { if (open && !box.contains(e.target as Node)) open = false; }} />

<div class="box" bind:this={box} role="presentation" {onkeydown} onfocusout={(e) => { if (e.relatedTarget && !box.contains(e.relatedTarget as Node)) open = false; }}>
  <button bind:this={button} class="flag" type="button" aria-expanded={open} aria-controls="languages" aria-label={label} title={label} onclick={() => (open = !open)}>
    <Flag language={i18n.language} />
  </button>
  <ul id="languages" hidden={!open}>
    {#each LANGUAGES as language (language)}
      <li><button type="button" lang={language} aria-pressed={i18n.language === language} onclick={() => choose(language)}><Flag {language} />{i18n.t(`lang.${language}`)}</button></li>
    {/each}
  </ul>
</div>

<style>
  .box { position: relative; }
  button { font: inherit; color: var(--text); cursor: pointer; }
  .flag { display: grid; place-items: center; width: 52px; height: var(--tap); margin-right: -11px; padding: 0; border: 0; border-radius: var(--rjp-radius-md); background: none; }
  .flag:is(:hover, [aria-expanded='true']) { background: color-mix(in srgb, var(--text) 12%, transparent); }
  ul {
    position: absolute; top: calc(100% + 6px); right: -11px; min-width: 190px; margin: 0; padding: 6px; list-style: none;
    border-radius: var(--rjp-radius-md); background: var(--surface); box-shadow: 0 0 0 1px var(--line), 0 10px 30px rgb(0 0 0 / 0.2);
  }
  li button { display: flex; align-items: center; gap: 14px; width: 100%; min-height: 48px; padding: 0 14px; border: 0; border-radius: var(--rjp-radius-sm); background: none; font-weight: 600; text-align: left; }
  li button:hover { background: color-mix(in srgb, var(--text) 10%, transparent); }
  li button[aria-pressed='true'] { background: var(--text); color: var(--surface); }
</style>

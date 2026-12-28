<script lang="ts">
  // Care that was not logged when it was given: what it was, and when. Stands with the care log, because it is not for every day.
  import type { CareEventType } from '@rjp/care-engine';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import IconButton from '#lib/ui/IconButton.svelte';
  import { localTimestamp } from '#lib/userdb/time.ts';

  let { types, onlog }: { types: readonly CareEventType[]; onlog: (type: CareEventType, at: Date) => void } = $props();
  const t = $derived(i18n.t);

  const DAY = 86_400_000;
  /** As a date and time field writes it, without the zone. */
  const field = (date: Date) => localTimestamp(date).slice(0, 16);

  let dialog = $state<HTMLDialogElement>();
  let type = $state<CareEventType>('watered');
  let at = $state('');
  let latest = $state('');

  function open(): void {
    type = 'watered';
    latest = field(new Date());
    // For today there are the buttons below the plant.
    at = field(new Date(Date.now() - DAY));
    dialog?.showModal();
  }

  function save(event: SubmitEvent): void {
    event.preventDefault();
    dialog?.close();
    onlog(type, new Date(at));
  }
</script>

<IconButton look="quiet" icon="more" label={t('past.title')} aria-haspopup="dialog" onclick={open} />

<dialog bind:this={dialog} aria-labelledby="past" onclick={(e) => { if (e.target === dialog) dialog?.close(); }}>
  <form onsubmit={save}>
    <h2 id="past">{t('past.title')}</h2>
    <fieldset>
      <legend>{t('past.what')}</legend>
      <div class="options">
        {#each types as value (value)}
          <label><input type="radio" name="past" {value} bind:group={type} /><span>{t(`care_event.${value}`)}</span></label>
        {/each}
      </div>
    </fieldset>
    <label class="when">{t('past.when')}<input type="datetime-local" required min="2000-01-01T00:00" max={latest} bind:value={at} /></label>
    <div class="actions">
      <button type="submit" class="button">{t('plants.save')}</button>
      <button type="button" class="button secondary" onclick={() => dialog?.close()}>{t('sync.cancel')}</button>
    </div>
  </form>
</dialog>

<style>
  dialog { width: min(480px, calc(100vw - 32px)); padding: 0; border: 0; border-radius: var(--rjp-radius-md); background: var(--bg); color: var(--text); }
  dialog::backdrop { background: rgb(0 0 0 / 0.6); }
  form { display: grid; gap: 24px; padding: 24px; }
  h2 { margin: 0; font-size: 1.5rem; }
  fieldset { min-width: 0; margin: 0; padding: 0; border: 0; }
  legend, .when { font-weight: 700; }
  legend { padding: 0; margin-bottom: 10px; }
  .options { display: flex; flex-wrap: wrap; gap: 8px; }
  .options label { position: relative; }
  .options input { position: absolute; inset: 0; width: 100%; height: 100%; margin: 0; opacity: 0; cursor: pointer; }
  .options span { display: flex; align-items: center; min-height: var(--tap); padding: 0 14px; border: 2px solid var(--text); border-radius: var(--rjp-radius-md); font-weight: 600; }
  .options :checked + span { background: var(--text); color: var(--bg); }
  .options :focus-visible + span { outline: 3px solid var(--text); outline-offset: 3px; }
  .when { display: grid; gap: 10px; }
  .when input {
    width: 100%; min-width: 0; min-height: 52px; padding: 0 12px; border: 2px solid var(--control); border-radius: var(--rjp-radius-sm);
    background: var(--surface); color: var(--text); font: inherit; font-weight: 400;
  }
  .actions { display: flex; flex-wrap: wrap; gap: var(--rjp-spacing-sm); }
</style>

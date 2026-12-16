<script lang="ts">
  import { i18n, LANGUAGES, type Language } from '#lib/i18n/index.svelte.ts';
</script>

<svelte:head><title>{i18n.t('settings.title')} · {i18n.t('app.name')}</title></svelte:head>

<h1>{i18n.t('settings.title')}</h1>

<section class="card">
  <fieldset>
    <legend>{i18n.t('settings.language')}</legend>
    {#each LANGUAGES as lang (lang)}
      <label>
        <input type="radio" name="language" value={lang} checked={i18n.language === lang}
          onchange={() => i18n.set(lang as Language)} />
        {i18n.t(`lang.${lang}`)}
      </label>
    {/each}
  </fieldset>
</section>

<h2>{i18n.t('settings.about')}</h2>
<section class="card"><p>{i18n.t('settings.about.body')}</p></section>

<style>
  fieldset { border: 0; margin: 0; padding: 0; display: grid; gap: var(--rjp-spacing-sm); }
  legend { font-weight: 700; margin-bottom: var(--rjp-spacing-sm); }
  label { display: flex; align-items: center; gap: var(--rjp-spacing-sm); min-height: var(--tap); }
  input { width: 22px; height: 22px; accent-color: var(--primary); }
</style>

<script lang="ts">
  // Who made the photo and its licence, which the licences ask for. `short` is for below a small photo.
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import type { SpeciesImage } from '#lib/plantdb/query.ts';
  import { photoAuthor } from '#lib/plants/format.ts';

  let { image, short = false }: { image: SpeciesImage; short?: boolean } = $props();

  const LICENCE_URLS: Record<string, string> = {
    'CC0-1.0': 'https://creativecommons.org/publicdomain/zero/1.0/',
    'CC-BY-4.0': 'https://creativecommons.org/licenses/by/4.0/',
    'CC-BY-SA-4.0': 'https://creativecommons.org/licenses/by-sa/4.0/'
  };
  const author = $derived(photoAuthor(image.attribution));
  // CC-BY-SA-4.0 -> CC BY-SA 4.0 (the way Creative Commons writes it)
  const licence = $derived(image.licence.replace(/^CC-/, 'CC ').replace(/-(\d)/, ' $1'));
</script>

<a href={image.sourceUrl} target="_blank" rel="noopener noreferrer"
  >{#if short}{author ?? 'iNaturalist'}{:else}{author ? i18n.t('photo.credit', { author }) : i18n.t('photo.credit_anonymous')}{/if}</a>
· {#if LICENCE_URLS[image.licence]}<a href={LICENCE_URLS[image.licence]} target="_blank" rel="noopener noreferrer">{licence}</a>{:else}{licence}{/if}

<style>
  a { color: inherit; }
</style>

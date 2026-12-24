<script lang="ts">
  // The code of this device: its plants, and ways to keep it.
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import IconButton from '#lib/ui/IconButton.svelte';
  import CodeShelf from './CodeShelf.svelte';
  import { codeLink, codeNames } from './code.ts';

  let { entropy }: { entropy: Uint8Array } = $props();
  const t = $derived(i18n.t);
  const names = $derived(codeNames(entropy));
  let copied = $state(false);

  async function copy(): Promise<void> {
    try {
      await navigator.clipboard.writeText(names.join(' '));
      copied = true;
    } catch {
      copied = false;
    }
  }

  function save(): void {
    const list = names.map((name, i) => `${i + 1}. ${name}`).join('\n');
    const url = URL.createObjectURL(new Blob([t('sync.file_text', { names: list, link: codeLink(entropy) })], { type: 'text/plain' }));
    const a = document.createElement('a');
    a.href = url;
    a.download = t('sync.file_name');
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 10_000);
  }
</script>

<CodeShelf {names} />
<div class="actions">
  <IconButton icon="save" label={t('sync.save_file')} onclick={save} />
  <IconButton icon={copied ? 'check' : 'copy'} label={t(copied ? 'sync.copied' : 'sync.copy')} onclick={copy} />
  <span class="sr-only" role="status">{copied ? t('sync.copied') : ''}</span>
</div>

<style>
  .actions { display: flex; flex-wrap: wrap; gap: var(--rjp-spacing-sm); }
</style>

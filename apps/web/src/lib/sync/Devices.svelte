<script lang="ts">
  // The devices that sync, and shutting one out.
  import { Laptop, Smartphone } from '@lucide/svelte';
  import { i18n } from '#lib/i18n/index.svelte.ts';
  import { localDate } from '#lib/userdb/time.ts';
  import type { Device } from './device.ts';
  import { sync } from './index.svelte.ts';
  import { errorText } from './texts.ts';

  const t = $derived(i18n.t);
  let asking = $state<string>();
  let busy = $state(false);
  let problem = $state<string>();

  const name = (d: Device): string => d.name || t('sync.devices_unknown');
  const phone = (d: Device): boolean => d.app === 'android' || d.app === 'ios' || /^(iPhone|iPad|Android)/.test(d.name);

  function seen(d: Device): string {
    if (d.id === sync.device) return t('sync.devices_this');
    if (!d.seen) return '';
    if (d.seen >= localDate()) return t('sync.devices_today');
    const date = new Intl.DateTimeFormat(i18n.language, { day: 'numeric', month: 'long', year: 'numeric', timeZone: 'UTC' }).format(new Date(d.seen));
    return t('sync.devices_seen', { date });
  }

  async function remove(id: string): Promise<void> {
    busy = true;
    problem = undefined;
    try {
      await sync.remove(id);
      asking = undefined;
    } catch (e) {
      problem = errorText(t, e);
    } finally {
      busy = false;
    }
  }
</script>

<ul>
  {#each sync.devices as device (device.id)}
    <li>
      <div class="device">
        {#if phone(device)}<Smartphone size={24} aria-hidden="true" />{:else}<Laptop size={24} aria-hidden="true" />{/if}
        <p><b>{name(device)}</b><span class="muted small">{seen(device)}</span></p>
        {#if device.id !== sync.device && asking !== device.id}
          <button class="button secondary" type="button" disabled={busy} aria-label={t('sync.devices_remove_name', { name: name(device) })}
            onclick={() => { asking = device.id; problem = undefined; }}>{t('sync.devices_remove')}</button>
        {/if}
      </div>
      {#if asking === device.id}
        <div class="confirm">
          <p>{t('sync.devices_confirm')}</p>
          <p>{t('sync.devices_code')}</p>
          {#if problem}<p role="alert">{problem}</p>{/if}
          <div class="actions">
            <button class="button" type="button" disabled={busy} onclick={() => remove(device.id)}>{t(busy ? 'sync.looking' : 'sync.devices_remove')}</button>
            <button class="button secondary" type="button" disabled={busy} onclick={() => (asking = undefined)}>{t('sync.cancel')}</button>
          </div>
        </div>
      {/if}
    </li>
  {/each}
</ul>

<style>
  ul { list-style: none; margin: 0; padding: 0; display: grid; gap: 4px; }
  li { display: grid; gap: 8px; }
  .device { display: flex; align-items: center; gap: 14px; min-height: 56px; }
  .device :global(svg) { flex: none; }
  .device p { flex: 1; min-width: 0; margin: 0; display: grid; overflow-wrap: anywhere; }
  .confirm { display: grid; gap: 12px; padding: 16px; border-radius: var(--rjp-radius-sm); background: var(--surface); }
  .confirm p { margin: 0; }
  .actions { display: flex; flex-wrap: wrap; gap: var(--rjp-spacing-sm); }
</style>

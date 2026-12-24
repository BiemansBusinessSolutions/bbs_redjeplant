<script lang="ts">
  // A button that is an icon. Its name is there for screen readers and shows when a mouse rests on it. `word` writes the
  // name next to the icon as well. With `href` it opens another screen of the app.
  import type { HTMLAnchorAttributes, HTMLButtonAttributes } from 'svelte/elements';
  import ActionIcon, { type ActionIconName } from './ActionIcon.svelte';

  type Props = {
    icon: ActionIconName;
    label: string;
    word?: boolean;
    /** `quiet` has no border, `main` is what most people come for, `due` is what the plant needs today. */
    look?: 'line' | 'quiet' | 'main' | 'due';
    href?: string;
  } & Omit<HTMLButtonAttributes & HTMLAnchorAttributes, 'type' | 'href'>;
  let { icon, label, word = false, look = 'line', href, class: extra, ...rest }: Props = $props();
</script>

{#if href}
  <a {...rest} {href} class={['icon-button', look, extra]} aria-label={label} title={word ? undefined : label}>
    <ActionIcon name={icon} size={icon === 'water' ? 32 : 26} />{#if word}<span class="word">{label}</span>{/if}
  </a>
{:else}
  <button {...rest} type="button" class={['icon-button', look, extra]} aria-label={label} title={word ? undefined : label}>
    <ActionIcon name={icon} size={icon === 'water' ? 32 : 26} />{#if word}<span class="word">{label}</span>{/if}
  </button>
{/if}

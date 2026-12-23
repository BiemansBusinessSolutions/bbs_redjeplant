<script lang="ts">
  // The watering can, with a coin that falls into it. Its opening is around (330, 110).
  let { coin = 0, tilt = 0 }: { coin?: number; tilt?: number } = $props();
</script>

<g transform="rotate({tilt * 35} 330 200)">
  <path d="M252 140C150 90 130 250 262 262" fill="none" stroke="#C93A1B" stroke-width="22" stroke-linecap="round" />
  <path d="M385 268L486 128" stroke="#C93A1B" stroke-width="30" />
  <path d="M462 102L526 148L512 160L450 116z" fill="#FF5A36" stroke="#FF5A36" stroke-width="8" stroke-linejoin="round" />
  <ellipse cx="330" cy="112" rx="84" ry="20" fill="#7E1F0C" />
  {#if coin < 1}
    <g transform="translate(330 {20 + coin * 170})">
      <circle r="44" fill="#F5A300" /><circle r="34" fill="#FFC933" />
      <text y="17" text-anchor="middle" font-size="48" font-weight="800" fill="#2A1240">€</text>
    </g>
  {/if}
  <path d="M246 112A84 20 0 0 0 414 112L402 286Q400 300 386 300H274Q260 300 258 286z" fill="#FF5A36" />
</g>

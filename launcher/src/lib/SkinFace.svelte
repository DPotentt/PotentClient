<script lang="ts">
  // An account's face, or the first letter of its name until the skin is there.
  import { Skin } from './skin';
  import { accountsState } from './state.svelte';
  let {
    account,
    address = accountsState.skins[account.id] ?? null,
    size = 36,
  }: { account: { id: string; name: string }; address?: string | null; size?: number } = $props();

  let canvas = $state<HTMLCanvasElement>();
  let drawn = $state(false);

  $effect(() => {
    if (!address || !canvas) return;
    const target = canvas;
    Skin.load(address, false).then(
      (skin) => {
        skin.drawFace(target);
        drawn = true;
      },
      () => {},
    );
  });
</script>

<span class="face" style="width:{size}px; height:{size}px; font-size:{size * 0.45}px" aria-hidden="true">
  {#if !drawn}{account.name.slice(0, 1).toUpperCase()}{/if}
  {#if address}<canvas bind:this={canvas} class={{ drawn }}></canvas>{/if}
</span>

<style>
  .face {
    position: relative;
    flex-shrink: 0;
    display: grid;
    place-items: center;
    border-radius: 7px;
    overflow: hidden;
    font-weight: 700;
    color: #fff;
    background: #6d28d9;
  }

  canvas {
    position: absolute;
    inset: 0;
    width: 100%;
    height: 100%;
    opacity: 0;
    image-rendering: pixelated;
  }

  canvas.drawn {
    opacity: 1;
  }
</style>

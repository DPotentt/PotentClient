<script lang="ts">
  import Icon from './Icon.svelte';
  import type { ContentKind } from './types';

  let { url, kind, size = 48 }: { url: string | null | undefined; kind: ContentKind; size?: number } = $props();
  let failed = $state<string | null>(null);
</script>

<span style="width:{size}px; height:{size}px">
  {#if url && failed !== url}
    <img src={url} alt="" loading="lazy" onerror={() => (failed = url)} />
  {:else}
    <Icon name={kind === 'mod' ? 'cube' : kind === 'shader' ? 'sun' : 'image'} size={size * 0.5} />
  {/if}
</span>

<style>
  span {
    flex-shrink: 0;
    display: grid;
    place-items: center;
    overflow: hidden;
    border-radius: 8px;
    color: var(--accent-bright);
    background: var(--accent-soft);
  }

  img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
</style>

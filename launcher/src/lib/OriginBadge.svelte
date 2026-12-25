<script lang="ts">
  import { originLabel } from './format';
  import type { Origin } from './types';

  let {
    origin,
    fetchedAt,
    loading = false,
    onrefresh,
  }: { origin: Origin; fetchedAt: number; loading?: boolean; onrefresh?: () => void } = $props();

  const stale = $derived(origin.kind === 'cache' && origin.stale);
  const tooltip = $derived(origin.kind === 'cache' && origin.error ? origin.error : undefined);
</script>

<!-- One element, so a parent's flex layout keeps the badge and its refresh button together. -->
<span class="origin">
  <span class={['badge', { warn: stale }]} title={tooltip}>{originLabel(origin, fetchedAt)}</span>
  {#if onrefresh}
    <button class="ghost refresh" onclick={onrefresh} disabled={loading} title="Refresh" aria-label="Refresh">
      <svg width="14" height="14" viewBox="0 0 24 24" class={{ spin: loading }} aria-hidden="true">
        <path
          d="M20 12a8 8 0 1 1-2.34-5.66M20 4v5h-5"
          fill="none"
          stroke="currentColor"
          stroke-width="2.2"
          stroke-linecap="round"
          stroke-linejoin="round"
        />
      </svg>
    </button>
  {/if}
</span>

<style>
  .origin {
    display: inline-flex;
    align-items: center;
    gap: 8px;
    flex-shrink: 0;
  }

  .refresh {
    padding: 4px 6px;
    display: inline-flex;
  }

  .spin {
    animation: spin 0.9s linear infinite;
  }

  @keyframes spin {
    to {
      transform: rotate(360deg);
    }
  }
</style>

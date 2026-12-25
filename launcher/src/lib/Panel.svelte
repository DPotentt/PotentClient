<script lang="ts">
  import type { Snippet } from 'svelte';
  import type { LoadStatus } from './loadable.svelte';

  let {
    title,
    status = 'ready',
    error = null,
    onretry,
    actions,
    children,
  }: {
    title: string;
    status?: LoadStatus;
    error?: string | null;
    onretry?: () => void;
    actions?: Snippet;
    children: Snippet;
  } = $props();
</script>

<section class="panel">
  <header>
    <h2>{title}</h2>
    {#if actions}<div class="actions">{@render actions()}</div>{/if}
  </header>
  {#if status === 'loading'}
    <div class="loading" aria-busy="true">
      <span class="bar"></span><span class="bar short"></span><span class="bar"></span>
    </div>
  {:else if status === 'error'}
    <div class="note bad error">
      <p>{error ?? 'Something went wrong.'}</p>
      {#if onretry}<button onclick={onretry}>Retry</button>{/if}
    </div>
  {:else}
    {@render children()}
  {/if}
</section>

<style>
  .panel {
    border: 1px solid var(--border);
    background: var(--surface);
    border-radius: var(--radius-lg);
    padding: 18px 20px 20px;
    min-width: 0;
  }

  header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    margin-bottom: 14px;
    min-height: 30px;
  }

  h2 {
    font-size: 20px;
    font-weight: 700;
    letter-spacing: -0.01em;
    white-space: nowrap;
  }

  .actions {
    display: flex;
    align-items: center;
    gap: 8px;
  }

  .loading {
    display: flex;
    flex-direction: column;
    gap: 10px;
  }

  .bar {
    display: block;
    height: 12px;
    border-radius: 6px;
    background: var(--surface-3);
    animation: wait 0.9s infinite alternate ease-in-out;
  }

  .bar.short {
    width: 60%;
  }

  @keyframes wait {
    to {
      opacity: 0.4;
    }
  }

  .error {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
  }

  .error p {
    min-width: 0;
    overflow-wrap: anywhere;
  }

  .error button {
    flex-shrink: 0;
  }
</style>

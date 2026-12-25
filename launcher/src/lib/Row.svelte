<script lang="ts">
  // One setting: its name and what it does at the left, the control at the right or below.
  import type { Snippet } from 'svelte';
  import { find } from './find.svelte';

  let {
    title,
    text,
    words = '',
    control,
    children,
    errors = [],
  }: {
    title: string;
    text?: string;
    /** Other words that find this setting. */
    words?: string;
    control?: Snippet;
    children?: Snippet;
    errors?: string[];
  } = $props();
</script>

{#if find.fits(title, text, words)}
  <div class="row" data-row>
    <div class="line">
      <div class="about">
        <strong>{title}</strong>
        {#if text}<p class="muted">{text}</p>{/if}
      </div>
      {@render control?.()}
    </div>
    {@render children?.()}
    {#each errors as error (error)}<p class="error" role="alert">{error}</p>{/each}
  </div>
{/if}

<style>
  .row {
    display: flex;
    flex-direction: column;
    gap: 12px;
    padding: 15px 0;
    border-top: 1px solid var(--border);
  }

  .row:first-child {
    border-top: none;
  }

  .line {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 24px;
  }

  .about {
    min-width: 0;
  }

  p {
    max-width: 620px;
    font-size: 13px;
  }

  .error {
    color: var(--danger);
  }
</style>

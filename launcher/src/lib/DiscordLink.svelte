<script lang="ts">
  // The player's account on Discord: connect it with one button, or take it away again.
  import Icon from './Icon.svelte';
  import { plusState } from './plus.svelte';
</script>

{#if plusState.view.offer?.discord && plusState.view.me}
  <div class="row">
    {#if plusState.view.status?.discord}
      <span class="done"><Icon name="check" size={16} /> Connected</span>
      <button onclick={() => plusState.act({ do: 'unlink_discord' })} disabled={plusState.busy}>Disconnect</button>
    {:else}
      <button class="with-icon" onclick={() => plusState.connectDiscord()} disabled={plusState.busy}>
        <Icon name="discord" size={16} /> {plusState.linking ? 'Open the page again' : 'Link Discord'}
      </button>
    {/if}
  </div>
  {#if plusState.linking}
    <p class="muted waiting" role="status">Press Authorize on Discord's page in your browser. This changes by itself.</p>
  {/if}
{/if}

<style>
  .row {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 8px;
    margin-top: 8px;
  }

  .done {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    margin-right: 6px;
    font-weight: 700;
    color: var(--accent-bright);
  }

  .waiting {
    margin-top: 8px;
    font-size: 12.5px;
  }
</style>

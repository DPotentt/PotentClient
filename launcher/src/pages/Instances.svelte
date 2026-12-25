<script lang="ts">
  import { played } from '../lib/format';
  import GameMessage from '../lib/GameMessage.svelte';
  import Icon from '../lib/Icon.svelte';
  import InstanceChips from '../lib/InstanceChips.svelte';
  import InstanceDetails from '../lib/InstanceDetails.svelte';
  import InstanceDialog from '../lib/InstanceDialog.svelte';
  import InstanceIcon from '../lib/InstanceIcon.svelte';
  import JobProgress from '../lib/JobProgress.svelte';
  import PlayButton from '../lib/PlayButton.svelte';
  import { gameState, instancesState, nav } from '../lib/state.svelte';

  let dialog = $state<'new' | 'edit' | null>(null);
  const opened = $derived(instancesState.find(nav.instance));
  // The one played last first.
  const list = $derived(
    [...(instancesState.list ?? [])].sort((a, b) => Math.max(b.last_played ?? 0, b.created_at) - Math.max(a.last_played ?? 0, a.created_at)),
  );
</script>

<div class="page">
  <div class="page-inner">
    {#if opened}
      {#key opened.id}<InstanceDetails instance={opened} onedit={() => (dialog = 'edit')} />{/key}
    {:else}
      <header>
        <div>
          <h1 class="page-title">Instances</h1>
          <p class="muted">Each one is a Minecraft of its own, with its own version, worlds, mods and memory.</p>
        </div>
        <button class="primary new with-icon" onclick={() => (dialog = 'new')}><Icon name="plus" /> New instance</button>
      </header>

      <GameMessage />
      {#if gameState.busy}<JobProgress />{/if}
      {#if instancesState.error}<p class="note bad">{instancesState.error}</p>{/if}

      <div class="cards">
        {#each list as instance (instance.id)}
          <article>
            <button class="open" onclick={() => (nav.instance = instance.id)} aria-label="Open {instance.name}">
              <InstanceIcon id={instance.id} size={58} />
              <strong>{instance.name}</strong>
              <InstanceChips {instance} />
              <span class="muted">{played(instance)}</span>
            </button>
            <div class="actions">
              <PlayButton {instance} />
              <button onclick={() => (nav.instance = instance.id)}>Mods & options</button>
            </div>
          </article>
        {/each}
        <button class="add" onclick={() => (dialog = 'new')}>
          <span><Icon name="plus" size={26} /></span>
          New instance
        </button>
      </div>
    {/if}
  </div>
</div>

<InstanceDialog
  open={dialog !== null}
  instance={dialog === 'edit' ? opened : null}
  onclose={() => (dialog = null)}
  ondone={(id) => {
    dialog = null;
    nav.instance = id;
  }}
/>

<style>
  header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 16px;
  }

  .new {
    height: 44px;
    padding: 0 20px;
    border-radius: 8px;
    flex-shrink: 0;
  }

  .cards {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(258px, 1fr));
    gap: 14px;
  }

  article {
    display: flex;
    flex-direction: column;
    border-radius: 10px;
    background: var(--surface);
    border: 1px solid var(--border);
    border-bottom: 5px solid var(--fill);
    transition:
      transform 0.2s var(--ease),
      border-color 0.2s;
  }

  article:hover {
    transform: translateY(-3px);
    border-color: var(--border-strong);
    border-bottom-color: var(--fill-hover);
  }

  .open {
    flex: 1;
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    gap: 9px;
    padding: 18px 18px 12px;
    border: none;
    border-radius: 10px;
    background: none !important;
    text-align: left;
    overflow-wrap: anywhere;
  }

  .open strong {
    font-size: 18px;
    font-weight: 700;
    letter-spacing: -0.015em;
    line-height: 1.25;
  }

  .open .muted {
    font-size: 12.5px;
  }

  .actions {
    display: flex;
    /* "Install & play" needs more room than "Play". */
    flex-wrap: wrap;
    gap: 8px;
    padding: 4px 18px 18px;
  }

  .actions > :global(button) {
    flex: 1;
    justify-content: center;
    white-space: nowrap;
  }

  .add {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 12px;
    min-height: 200px;
    border: 2px dashed var(--border-strong);
    border-radius: 10px;
    background: rgba(26, 20, 41, 0.6);
    color: var(--muted);
    font-weight: 700;
  }

  .add:hover:not(:disabled) {
    color: var(--text);
    border-color: var(--accent-bright);
    background: var(--accent-soft);
  }

  .add span {
    display: grid;
    place-items: center;
    width: 52px;
    height: 52px;
    border-radius: 10px;
    color: var(--accent-bright);
    background: var(--accent-soft);
  }
</style>

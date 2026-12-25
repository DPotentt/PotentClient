<script lang="ts">
  // A small Play button for lists.
  import { api } from './api';
  import Icon from './Icon.svelte';
  import { accountsState, appState, gameState } from './state.svelte';
  import type { Instance } from './types';
  import { readyVersion } from './variant';

  let { instance, compact = false }: { instance: Instance; compact?: boolean } = $props();

  const running = $derived(gameState.busy && gameState.status.instance === instance.id);
  const ready = $derived(readyVersion(instance, gameState.installed) !== null);
  const text = $derived(running ? (gameState.running ? 'Running' : 'Starting…') : ready ? 'Play' : 'Install & play');

  function play(event: MouseEvent) {
    event.stopPropagation();
    if (accountsState.active?.needs_sign_in || (!accountsState.active && !appState.data?.demo)) void accountsState.signIn();
    else void gameState.run(api.playInstance(instance.id));
  }
</script>

<button class={['primary with-icon', { compact }]} disabled={gameState.busy} onclick={play} aria-label="{text}: {instance.name}" title={text}>
  <Icon name={ready || running ? 'play' : 'download'} size={compact ? 16 : 14} />
  {#if !compact}{text}{/if}
</button>

<style>
  .compact {
    width: 38px;
    height: 38px;
    padding: 0;
    flex-shrink: 0;
    justify-content: center;
    border-radius: 8px;
  }
</style>

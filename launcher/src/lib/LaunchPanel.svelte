<script lang="ts">
  // The Play button of an instance and what becomes of it: installing, playing, and what went wrong.
  import type { Snippet } from 'svelte';
  import { api } from './api';
  import { fileSize, timeAgo } from './format';
  import GameMessage from './GameMessage.svelte';
  import Icon from './Icon.svelte';
  import JobProgress from './JobProgress.svelte';
  import { accountsState, appState, gameState } from './state.svelte';
  import type { Instance } from './types';
  import { readyVersion } from './variant';

  let { instance, children }: { instance: Instance; children?: Snippet } = $props();

  const account = $derived(accountsState.active);
  const demo = $derived(appState.data?.demo === true && account === null);
  const mustSignIn = $derived(account ? account.needs_sign_in : !demo);
  const installed = $derived(gameState.installed?.find((v) => v.version === instance.version) ?? null);
  const ready = $derived(readyVersion(instance, gameState.installed) !== null);
  const loaded = $derived(accountsState.view !== null && gameState.installed !== null);
  const label = $derived(!loaded || (ready && !mustSignIn) ? 'Play' : mustSignIn ? 'Sign in to play' : 'Install & play');

  function press() {
    if (mustSignIn) void accountsState.signIn();
    else void gameState.run(api.playInstance(instance.id));
  }
</script>

<GameMessage />

{#if gameState.busy}
  <JobProgress />
{:else}
  <div class="launch-row">
    <button class="play" disabled={!loaded} onclick={press}>
      <Icon name={!loaded || (ready && !mustSignIn) ? 'play' : mustSignIn ? 'user' : 'download'} size={22} />
      <span>{label}</span>
      {#if demo}<span class="tag">Demo</span>{/if}
    </button>
    {@render children?.()}
  </div>
  <p class="hint">
    {#if !loaded}
      &nbsp;
    {:else if demo}
      Developer build: without an account, Play starts Minecraft's free demo.
      <button class="link" onclick={() => (accountsState.dialogOpen = true)}>Sign in</button> for the full game.
    {:else if mustSignIn}
      {account
        ? `Microsoft asks ${account.name} to sign in again.`
        : "Use the Microsoft account that owns Minecraft: Java Edition. You sign in on Microsoft's page; the launcher never sees your password."}
    {:else if ready && installed}
      {instance.last_played ? `Last played ${timeAgo(instance.last_played)}` : 'Ready to play'} · {fileSize(installed.size_bytes)} on disk
    {:else if installed}
      The install isn't finished. It continues where it stopped.
    {:else}
      The first start downloads the game and Java from Mojang{instance.loader === 'fabric' ? ', and Fabric from its own server' : ''}.
    {/if}
  </p>
{/if}

<style>
  .launch-row {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 14px;
    margin-top: 12px;
  }

  /* Leaves room for the figure in a small window. */
  @media (max-width: 1080px) {
    .launch-row {
      max-width: 420px;
    }
  }

  .play {
    display: inline-flex;
    align-items: center;
    gap: 10px;
    height: 58px;
    padding: 0 34px 0 28px;
    border: none;
    border-radius: 12px;
    font: 700 21px var(--font);
    white-space: nowrap;
    color: #fff;
    background: var(--fill);
  }

  .play:hover:not(:disabled) {
    background: var(--fill-hover);
  }

  .play:active:not(:disabled) {
    transform: translateY(2px);
  }

  .play:disabled {
    opacity: 0.6;
    filter: saturate(0.75);
  }

  .tag {
    font-size: 10.5px;
    font-weight: 700;
    letter-spacing: 0.08em;
    padding: 3px 7px;
    border-radius: 6px;
    background: rgba(0, 0, 0, 0.28);
  }

  .hint {
    max-width: 520px;
    font-size: 12.5px;
    color: var(--muted);
  }

  .link {
    padding: 0;
    border: none;
    background: none;
    font-weight: 700;
    color: var(--accent-bright);
  }

  .link:hover:not(:disabled) {
    background: none;
    text-decoration: underline;
  }
</style>

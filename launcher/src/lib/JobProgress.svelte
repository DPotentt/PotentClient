<script lang="ts">
  // The running install or game, with the button that ends it.
  import { api, errorMessage } from './api';
  import { fileSize, roughTime } from './format';
  import Icon from './Icon.svelte';
  import { describe, fraction, percent } from './progress';
  import ProgressBar from './ProgressBar.svelte';
  import { gameState } from './state.svelte';

  const activity = $derived(gameState.status.activity);
  const done = $derived(fraction(activity));
  const seconds = (ms: number) => `${(ms / 1000).toFixed(1)} s`;
  const installing = $derived(activity.state === 'checking' || activity.state === 'downloading');

  // When this download began, to work out how long the rest takes.
  let began = $state(0);
  const downloading = $derived(activity.state === 'downloading');
  $effect(() => {
    if (downloading) began = performance.now();
  });
  const left = $derived.by(() => {
    if (done === null || done < 0.03) return null;
    const seconds = (performance.now() - began) / 1000;
    return seconds < 3 ? null : (seconds * (1 - done)) / done;
  });

  const mod = $derived(activity.state === 'running' && !activity.closing ? activity.client_mod : null);
  let folderError = $state<string | null>(null);

  async function openMods(instance: string) {
    folderError = null;
    try {
      await api.openFolder('mods', instance);
    } catch (e) {
      folderError = errorMessage(e);
    }
  }

  const since = $derived(
    activity.state === 'running'
      ? new Date(activity.started_at * 1000).toLocaleTimeString(undefined, { hour: '2-digit', minute: '2-digit' })
      : '',
  );
</script>

<div class={['job', { running: activity.state === 'running' }]} aria-live="polite">
  {#if activity.state === 'running'}
    <div class="line">
      <span class="live" aria-hidden="true"></span>
      <div class="text">
        <strong>{gameState.subject ?? describe(activity)}</strong>
        <span class="muted">
          {activity.closing
            ? "It saves your world first. If nothing happens, force it to quit; what wasn't saved is lost."
            : `${describe(activity)} since ${since}. The game keeps running if you close the launcher.`}
        </span>
        {#if mod?.state === 'ready'}
          <span class="mod"><Icon name="check" size={14} /> Potent Client is active · {mod.graphics} · loaded in {seconds(mod.ready_ms)}</span>
        {/if}
      </div>
      <button class="end" onclick={() => gameState.run(api.openConsole())}><Icon name="terminal" size={15} /> Console</button>
      {#if activity.closing}
        <button class="danger" onclick={() => gameState.run(api.stopGame(true))}>Force quit</button>
      {:else}
        <button class="end" onclick={() => gameState.run(api.stopGame(false))}><Icon name="stop" size={14} /> Stop</button>
      {/if}
    </div>
    {#if mod?.state === 'ready' && mod.renderer_problem}
      <p class="muted details">
        The game draws with {mod.graphics} instead of the Potent renderer. The reason: {mod.renderer_problem}
      </p>
    {/if}
    {#if mod?.state === 'other_version'}
      <div class="other">
        <p>
          Another version of the Potent Client mod is running{mod.version ? ` (${mod.version})` : ''}, probably from your mods
          folder. Remove it there: this launcher brings the version that fits.
        </p>
        {#if gameState.status.instance}
          <button onclick={() => openMods(gameState.status.instance!)}>Open the mods folder</button>
        {/if}
      </div>
      {#if folderError}<p class="muted details">{folderError}</p>{/if}
    {/if}
  {:else}
    <div class="line">
      <div class="text">
        <strong>{describe(activity)}{#if done === null}…{/if}</strong>
      </div>
      {#if done !== null}<span class="percent">{percent(activity)}</span>{/if}
      {#if installing}<button class="end" onclick={() => gameState.run(api.cancelInstall())}>Cancel</button>{/if}
    </div>
    <ProgressBar value={done} label={describe(activity)} />
    <p class="muted details">
      {#if activity.state === 'downloading'}
        <span>{fileSize(activity.bytes_done)} of {fileSize(activity.bytes_total)}</span>
        <span>{activity.files_done.toLocaleString()} of {activity.files_total.toLocaleString()} files</span>
        {#if activity.bytes_per_second > 0}<span>{fileSize(activity.bytes_per_second)}/s</span>{/if}
        {#if left !== null}<span>about {roughTime(left)} left</span>{/if}
      {:else if activity.state === 'checking'}
        <span>Looking at what is already on this computer</span>
      {:else}
        <span>Worlds, settings and mods stay</span>
      {/if}
    </p>
  {/if}
</div>

<style>
  .job {
    display: flex;
    flex-direction: column;
    gap: 11px;
    width: 100%;
    padding: 16px 18px;
    border-radius: 10px;
    background: var(--surface);
    border: 1px solid var(--border);
  }

  .line {
    display: flex;
    align-items: center;
    gap: 14px;
  }

  .text {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
  }

  .text strong {
    font-size: 15.5px;
  }

  .text .muted {
    font-size: 12.5px;
  }

  .mod {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    margin-top: 3px;
    font-size: 12.5px;
    color: var(--accent-bright);
  }

  .other {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 9px 14px;
    padding-top: 11px;
    border-top: 1px solid var(--border);
    font-size: 13px;
  }

  .other p {
    flex: 1 1 280px;
    color: var(--warn);
  }

  .percent {
    font-size: 22px;
    font-weight: 850;
    letter-spacing: -0.02em;
    font-variant-numeric: tabular-nums;
  }

  .details {
    display: flex;
    flex-wrap: wrap;
    gap: 2px 16px;
    min-height: 19px;
    font-size: 12.5px;
    font-variant-numeric: tabular-nums;
  }

  .live {
    width: 11px;
    height: 11px;
    flex-shrink: 0;
    border-radius: 50%;
    background: var(--accent-bright);
    box-shadow: 0 0 0 5px rgba(168, 85, 247, 0.2);
  }

  .end,
  .danger {
    display: inline-flex;
    align-items: center;
    gap: 7px;
    flex-shrink: 0;
    font-weight: 700;
  }

  .danger {
    color: var(--danger);
    border-color: rgba(248, 113, 113, 0.4);
    background: var(--danger-soft);
  }
</style>

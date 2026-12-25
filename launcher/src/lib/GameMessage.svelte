<script lang="ts">
  // How the last install, check or game turned out, until it is dismissed.
  import { api, errorMessage } from './api';
  import { fileSize, roughTime } from './format';
  import Icon from './Icon.svelte';
  import ReportDialog from './ReportDialog.svelte';
  import { accountsState, appState, gameState, settingsState } from './state.svelte';
  import type { GameFile } from './types';

  // As WgpuDevice.java in the client mod calls it.
  const OWN_RENDERER = 'Potent (wgpu)';

  let fileError = $state<string | null>(null);
  let reportOpen = $state(false);
  const launcherCrashed = $derived(appState.data?.crashed_before ?? false);
  const problem = $derived(gameState.refusal ?? gameState.status.error);
  const crash = $derived(gameState.status.last_exit?.crashed ? gameState.status.last_exit : null);
  const ending = $derived.by(() => {
    if (!crash) return '';
    if (crash.code !== null) return ` (code ${crash.code})`;
    // Without a code and without a report, the system stopped it: for example when memory ran out.
    return crash.crash_report ? '' : ' (the system ended it)';
  });
  // What the mod has told, or what was chosen if the game didn't get that far.
  const withOwnRenderer = $derived.by(() => {
    const mod = crash?.client_mod;
    if (mod?.state === 'ready') return mod.graphics === OWN_RENDERER;
    return mod?.state === 'starting' && settingsState.view?.settings.graphics.backend === 'potent_wgpu';
  });
  // The mod changes how the world is drawn, and other mods may do that as well.
  const isWorldFaster = $derived(crash?.client_mod && settingsState.view?.settings.graphics.faster_world);
  const report = $derived(gameState.status.report);

  const plural = (n: number, one: string, many: string) => `${n.toLocaleString()} ${n === 1 ? one : many}`;
  const outcome = $derived.by(() => {
    if (!report) return null;
    if (report.job === 'removed') {
      return `Minecraft ${report.version} was removed, which freed ${fileSize(report.freed_bytes)}.`;
    }
    const { version, files, added, repaired, downloaded_bytes } = report;
    if (repaired > 0) {
      const missing = added > 0 ? ` and added ${plural(added, 'missing one', 'missing ones')}` : '';
      return `Minecraft ${version}: replaced ${plural(repaired, 'damaged file', 'damaged files')}${missing}.`;
    }
    if (added > 0) return `Minecraft ${version} is ready (${fileSize(downloaded_bytes)} downloaded).`;
    return `Minecraft ${version}: all ${files.toLocaleString()} files are in order.`;
  });

  const bad = $derived(Boolean(problem || crash || (launcherCrashed && !outcome)));

  async function open(file: GameFile) {
    fileError = null;
    try {
      await api.openGameFile(file);
    } catch (e) {
      fileError = errorMessage(e);
    }
  }

  function dismiss() {
    fileError = null;
    if (launcherCrashed && appState.data) {
      appState.data.crashed_before = false;
      void api.forgetLauncherCrash();
    }
    gameState.dismiss();
  }
</script>

{#if !gameState.busy && (problem || crash || outcome || launcherCrashed)}
  <div class={['message', { bad }]} role={bad ? 'alert' : 'status'}>
    <Icon name={bad ? 'alert' : 'check'} />
    <div class="body">
      {#if problem}
        <p>{#if gameState.subject}<strong>{gameState.subject}:</strong>{' '}{/if}{problem}</p>
        {#if accountsState.active?.needs_sign_in}
          <div class="actions"><button onclick={() => accountsState.signIn()}>Sign in again</button></div>
        {/if}
      {:else if crash}
        <p>
          <strong>Minecraft {crash.version} stopped unexpectedly</strong> after {roughTime(crash.seconds)}{ending}.
          {#if withOwnRenderer}
            It was drawn by the Potent renderer, which is experimental. If that happens again, choose another one in the
            settings, under Graphics.
          {:else if crash.client_mod?.state === 'starting'}
            It hadn't loaded yet. If that happens again, {#if isWorldFaster}turn off "Draw the world faster" in the settings, under
              Graphics. If that doesn't help,{/if} switch the instance to Fabric once, instead of Potent: then you know whether the Potent
            Client mod is the reason.
          {:else if isWorldFaster}
            If that happens again, turn off "Draw the world faster" in the settings, under Graphics: then you know whether that
            is the reason.
          {/if}
        </p>
        <div class="actions">
          {#if crash.crash_report}<button onclick={() => open('crash_report')}>Open the crash report</button>{/if}
          <button onclick={() => (reportOpen = true)}>Make a report</button>
          <button onclick={() => gameState.run(api.openConsole())}>Show in the console</button>
          <button onclick={() => open('log')}>Open the game's log</button>
        </div>
        {#if fileError}<p>{fileError}</p>{/if}
      {:else if outcome}
        <p>{outcome}</p>
      {:else}
        <p><strong>The launcher stopped unexpectedly the last time.</strong> If that happens again, a report helps to find out why.</p>
        <div class="actions"><button onclick={() => (reportOpen = true)}>Make a report</button></div>
      {/if}
    </div>
    <button class="ghost close" onclick={dismiss} aria-label="Dismiss" title="Dismiss"><Icon name="close" size={16} /></button>
  </div>
{/if}

<ReportDialog open={reportOpen} onclose={() => (reportOpen = false)} />

<style>
  .message {
    display: flex;
    gap: 12px;
    padding: 12px 10px 12px 14px;
    border-radius: 8px;
    font-size: 13.5px;
    color: var(--text);
    background: var(--surface);
    border: 1px solid var(--border);
  }

  .message > :global(svg) {
    flex-shrink: 0;
    margin-top: 1px;
    color: var(--accent-bright);
  }

  .bad {
    border-color: rgba(248, 113, 113, 0.45);
    background: #33161f;
  }

  .bad > :global(svg) {
    color: var(--danger);
  }

  .body {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
    gap: 9px;
    overflow-wrap: anywhere;
  }

  .actions {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
  }

  .close {
    align-self: flex-start;
    padding: 4px;
    display: inline-flex;
  }
</style>

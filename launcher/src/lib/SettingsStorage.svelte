<script lang="ts">
  // What the launcher's folder takes up, and how to make it smaller.
  import { api, errorMessage } from './api';
  import { fileSize, javaLabel, timeAgo } from './format';
  import Icon from './Icon.svelte';
  import { Loadable } from './loadable.svelte';
  import Row from './Row.svelte';
  import { appState, catalogState, confirmState, gameState, instancesState, nav } from './state.svelte';
  import type { InstalledVersion } from './types';

  const storage = new Loadable(() => api.storage());
  let message = $state<string | null>(null);
  const installed = $derived(gameState.installed ?? []);

  $effect(() => {
    // Measured when this is looked at, and again after a version came or went.
    void gameState.installed;
    if (nav.page === 'settings') void storage.load();
  });

  const parts = $derived.by(() => {
    const s = storage.data;
    if (!s) return [];
    const instances = s.instances.reduce((sum, { bytes }) => sum + bytes, 0);
    return [
      { label: 'Minecraft', bytes: s.game_files, colour: '#a855f7' },
      { label: 'Instances', bytes: instances, colour: '#e879f9' },
      { label: 'Java', bytes: s.java, colour: '#6366f1' },
      { label: 'Logs', bytes: s.logs, colour: '#f5b841' },
      { label: 'Cache', bytes: s.cache, colour: '#94a3b8' },
      { label: 'Other', bytes: s.other, colour: '#57506b' },
    ];
  });
  const usedBy = (folder: string) =>
    (instancesState.list ?? []).filter((instance) => instance.folder === folder).map((instance) => instance.name).join(', ');
  const newerFabric = (v: InstalledVersion) =>
    v.fabric_loader && catalogState.data?.fabric_loader && v.fabric_loader !== catalogState.data.fabric_loader ? catalogState.data.fabric_loader : null;

  async function clear(work: Promise<number>, what: string) {
    message = null;
    try {
      message = `${what}: ${fileSize(await work)} freed.`;
    } catch (e) {
      message = errorMessage(e);
    }
    void storage.load();
  }

  async function removeVersion(version: string) {
    const users = (instancesState.list ?? []).filter((instance) => instance.version === version).map((instance) => instance.name);
    const text = `Its files are deleted. Worlds, settings and mods stay${users.length > 0 ? `, and ${users.join(', ')} will download it again when you play` : ''}.`;
    if (await confirmState.ask({ title: `Remove Minecraft ${version}?`, text, action: 'Remove' })) await gameState.run(api.removeVersion(version));
  }

  function open(folder: 'data' | 'game_logs') {
    api.openFolder(folder).catch((e) => (message = errorMessage(e)));
  }
</script>

<Row title="What is stored" text={appState.data?.data_dir} words="space disk size overview folder">
  {#snippet control()}<button class="with-icon" onclick={() => open('data')}><Icon name="folder" size={16} /> Open</button>{/snippet}
  {#if storage.error}<p class="error">{storage.error}</p>{/if}
  <div class="bar" role="img" aria-label="Shares of the space">
    {#each parts as part (part.label)}
      {#if part.bytes > 0}<span style="flex:{part.bytes}; background:{part.colour}" title="{part.label}: {fileSize(part.bytes)}"></span>{/if}
    {/each}
  </div>
  <ul class="legend">
    {#each parts as part (part.label)}
      <li><span class="dot" style="background:{part.colour}"></span>{part.label} <strong>{fileSize(part.bytes)}</strong></li>
    {/each}
    {#if storage.data}<li class="total">Together <strong>{fileSize(storage.data.total)}</strong></li>{:else}<li class="muted">Measuring…</li>{/if}
  </ul>
</Row>

<Row title="Instances" text="Worlds, mods, resource packs and screenshots." words="profile usage worlds">
  <ul class="list">
    {#each [...(storage.data?.instances ?? [])].sort((a, b) => b.bytes - a.bytes) as { folder, bytes } (folder)}
      <li><span>{usedBy(folder) || `${folder} (no instance uses it)`}</span><span class="muted">{fileSize(bytes)}</span></li>
    {/each}
  </ul>
</Row>

<Row title="Installed Minecraft versions" text="Versions share files, so removing one can free less than its size." words="fabric update check repair remove">
  <ul class="list">
    {#each installed as v (v.version)}
      {const newer = $derived(newerFabric(v))}
      <li>
        <span>
          <strong>{v.version}</strong>
          <span class="muted small">
            {v.fabric_loader ? `Fabric ${v.fabric_loader} · ` : ''}{javaLabel(v.java_runtime)} · {fileSize(v.size_bytes)}{v.last_played ? ` · played ${timeAgo(v.last_played)}` : ''}{v.complete ? '' : ' · not finished'}
          </span>
        </span>
        <span class="actions">
          {#if newer}<button class="ghost" disabled={gameState.busy} onclick={() => gameState.run(api.updateFabric(v.version))}>Update Fabric to {newer}</button>{/if}
          <button class="ghost" disabled={gameState.busy} onclick={() => gameState.run(api.repairVersion(v.version))}>Check files</button>
          <button class="ghost" disabled={gameState.busy} onclick={() => removeVersion(v.version)}>Remove</button>
        </span>
      </li>
    {:else}
      <li class="muted">None yet. The first start of an instance downloads its version.</li>
    {/each}
  </ul>
</Row>

<Row title="Cache" text="News, version lists and pictures. The launcher fetches them again when it needs them.">
  {#snippet control()}<button onclick={() => clear(api.clearCache(), 'Cache cleared')}>Clear cache</button>{/snippet}
</Row>
<Row title="Game logs" text="What the console shows. The log of a running game stays." words="console">
  {#snippet control()}
    <span class="actions">
      <button class="with-icon" onclick={() => open('game_logs')}><Icon name="folder" size={16} /> Open</button>
      <button onclick={() => clear(api.clearLogs(), 'Logs deleted')}>Delete logs</button>
    </span>
  {/snippet}
  {#if message}<p class="muted" role="status">{message}</p>{/if}
</Row>

<style>
  .bar {
    display: flex;
    gap: 2px;
    height: 14px;
    overflow: hidden;
    border-radius: 7px;
    background: rgba(255, 255, 255, 0.06);
  }

  .bar span {
    min-width: 3px;
  }

  ul {
    margin: 0;
    padding: 0;
    list-style: none;
  }

  .legend {
    display: flex;
    flex-wrap: wrap;
    gap: 5px 18px;
    font-size: 13px;
    color: var(--muted);
  }

  .legend strong {
    color: var(--text);
  }

  .total {
    margin-left: auto;
  }

  .dot {
    display: inline-block;
    width: 9px;
    height: 9px;
    margin-right: 7px;
    border-radius: 3px;
  }

  .list li {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 16px;
    padding: 6px 12px;
    border-radius: 7px;
  }

  .list li:nth-child(odd) {
    background: rgba(255, 255, 255, 0.035);
  }

  .actions {
    display: flex;
    flex-wrap: wrap;
    justify-content: flex-end;
    gap: 6px;
  }

  .small {
    margin-left: 8px;
    font-size: 12.5px;
  }

  .error {
    color: var(--danger);
  }
</style>

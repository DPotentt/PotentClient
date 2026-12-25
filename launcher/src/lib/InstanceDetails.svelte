<script lang="ts">
  // One instance: what is in it, what it is made of, and what can be done with it.
  import { api, errorMessage } from './api';
  import { InstanceContent, KINDS } from './content.svelte';
  import { fileSize, formatDate, gib, played, timeAgo } from './format';
  import Icon from './Icon.svelte';
  import InstanceChips from './InstanceChips.svelte';
  import InstanceIcon from './InstanceIcon.svelte';
  import LaunchPanel from './LaunchPanel.svelte';
  import ModIcon from './ModIcon.svelte';
  import ProblemList from './ProblemList.svelte';
  import { catalogState, confirmState, gameState, instancesState, nav, settingsState } from './state.svelte';
  import Switch from './Switch.svelte';
  import type { ContentItem, ContentKind, Folder, Instance } from './types';

  let { instance, onedit }: { instance: Instance; onedit: () => void } = $props();

  const content = new InstanceContent();
  let kind = $state<ContentKind>('mod');
  let problem = $state<string | null>(null);

  const installed = $derived(gameState.installed?.find((v) => v.version === instance.version) ?? null);
  const newerFabric = $derived(
    installed?.fabric_loader && catalogState.data?.fabric_loader && installed.fabric_loader !== catalogState.data.fabric_loader
      ? catalogState.data.fabric_loader
      : null,
  );
  const items = $derived(content.items?.filter((item) => item.kind === kind) ?? []);
  const shared = $derived((instancesState.list ?? []).filter((other) => other.folder === instance.folder && other.id !== instance.id));
  const current = $derived(KINDS.find((k) => k.id === kind)!);
  const settings = $derived(settingsState.view);
  const size = $derived(instance.window ?? settings?.settings.display ?? null);
  const FOLDERS: Record<ContentKind, Folder> = { mod: 'mods', resource_pack: 'resource_packs', shader: 'shaders' };
  // Changing files under a running game would confuse it.
  const playing = $derived(gameState.running && gameState.status.instance === instance.id);

  $effect(() => {
    void instance.version;
    void instance.loader;
    if (nav.page === 'instances') void content.open(instance.id).then(() => content.check(false));
  });

  const updates = $derived(content.updates.filter((update) => update.kind === kind));

  function open(folder: Folder) {
    problem = null;
    api.openFolder(folder, instance.id).catch((e) => (problem = errorMessage(e)));
  }

  async function removeItem(item: ContentItem) {
    const question = { title: `Remove ${item.name}?`, text: 'It goes to the trash, so you can still get it back from there.', action: 'Remove' };
    if (await confirmState.ask(question)) await content.remove(item);
  }

  async function remove() {
    const text =
      shared.length > 0
        ? `Its worlds and mods stay, because ${shared.map((other) => other.name).join(', ')} ${shared.length === 1 ? 'uses' : 'use'} the same folder.`
        : 'Its folder with all worlds, mods and screenshots goes to the trash.';
    if (!(await confirmState.ask({ title: `Remove ${instance.name}?`, text, action: 'Remove' }, true))) return;
    problem = null;
    try {
      await instancesState.remove(instance.id);
      nav.instance = null;
    } catch (e) {
      problem = errorMessage(e);
    }
  }
</script>

<button class="ghost with-icon back" onclick={() => (nav.instance = null)}><Icon name="back" size={16} /> All instances</button>

<header>
  <InstanceIcon id={instance.id} size={84} />
  <div class="title">
    <h1 class="page-title">{instance.name}</h1>
    <div class="facts">
      <InstanceChips {instance} />
      <span class="muted">{played(instance)}</span>
    </div>
  </div>
</header>

<div class="launch"><LaunchPanel {instance} /></div>
{#if problem}<p class="note bad" role="alert">{problem}</p>{/if}

<div class="columns">
  <section class="box">
    <div class="tabs">
      <div class="segmented">
        {#each KINDS as k (k.id)}
          {const amount = $derived(content.items?.filter((item) => item.kind === k.id).length ?? 0)}
          <button class={{ active: kind === k.id }} aria-pressed={kind === k.id} onclick={() => (kind = k.id)}>{k.label}{amount ? ` ${amount}` : ''}</button>
        {/each}
      </div>
      <span class="spacer"></span>
      {#if updates.length > 0}
        <button class="with-icon" disabled={playing || content.working.size > 0} title={playing ? 'Close Minecraft first' : ''} onclick={() => content.update(updates)}>
          <Icon name="download" size={16} />
          {content.working.size > 1 ? 'Updating…' : updates.length === 1 ? 'Update 1' : `Update all ${updates.length}`}
        </button>
      {:else if items.length > 0}
        <button class="ghost with-icon" disabled={content.checking} onclick={() => content.check(true)} title="Only the checksums of your files go to Modrinth">
          <Icon name="download" size={16} /> {content.checking ? 'Checking…' : 'Updates'}
        </button>
      {/if}
      <button class="ghost with-icon" onclick={() => open(FOLDERS[kind])} title="Files you put there show up here"><Icon name="folder" size={16} /> Folder</button>
      <button class="primary with-icon" onclick={() => nav.browse(kind, instance.id)}><Icon name="plus" size={16} /> Add</button>
    </div>

    {#if content.error}<p class="note bad" role="alert">{content.error}</p>{/if}
    {#if content.message}<p class="note" role="status">{content.message}</p>{/if}
    {#if kind === 'mod'}<ProblemList {content} onsearch={(text) => nav.browse('mod', instance.id, text)} />{/if}
    {#if kind === 'mod' && instance.loader === 'vanilla'}
      <p class="note warn">Vanilla Minecraft doesn't load mods. Choose Potent Client or Fabric with "Edit" to use them.</p>
    {:else if playing && items.length > 0}
      <p class="note">Minecraft is running. Changes here count from the next start.</p>
    {/if}
    {#if content.items && items.length === 0}
      <div class="empty">
        <ModIcon url={null} {kind} size={58} />
        <p>No {current.label.toLowerCase()} yet.</p>
        <button onclick={() => nav.browse(kind, instance.id)}>Find {current.label.toLowerCase()}</button>
      </div>
    {/if}
    <ul>
      {#each items as item (item.file)}
        {const update = $derived(content.updateOf(item))}
        <li class={{ off: !item.enabled }}>
          <ModIcon url={item.source?.icon_url} {kind} size={42} />
          <div class="about">
            <div class="name">
              <strong>{item.name}</strong>
              <span class="faint">{item.version ?? item.source?.version_number ?? ''}</span>
            </div>
            <span class="muted text" title={item.file}>{item.description || item.file}</span>
          </div>
          {#if update}
            <button class="update" disabled={playing || content.working.size > 0} onclick={() => content.update([update])} title="From {update.from} to {update.to}">
              {content.isWorking(item) ? 'Updating…' : `Update to ${update.to}`}
            </button>
          {:else}
            <span class="faint size">{fileSize(item.size_bytes)}</span>
          {/if}
          <Switch label="{item.name} is on" checked={item.enabled} onchange={(on) => content.setEnabled(item, on)} />
          <button class="ghost icon" onclick={() => removeItem(item)} aria-label="Remove {item.name}" title="Remove"><Icon name="trash" size={17} /></button>
        </li>
      {/each}
    </ul>
    {#if items.length > 0 && kind !== 'mod'}
      <p class="faint small">
        {kind === 'resource_pack' ? "Choose the packs you want in Minecraft's options, under Resource Packs." : 'Shader packs need a shader mod such as Iris. It has not been tested together with Potent Client yet.'}
      </p>
    {/if}
  </section>

  <aside class="box">
    <dl class="kv">
      <dt>Memory</dt>
      <dd>{instance.memory_mb ? gib(instance.memory_mb) : `${gib(settings?.effective_memory_mb ?? 2048)} (as in the settings)`}</dd>
      <dt>Window</dt>
      <dd>{size ? (size.fullscreen ? 'Fullscreen' : `${size.width}×${size.height}`) : ''}{instance.window ? '' : ' (as in the settings)'}</dd>
      <dt>Fabric</dt>
      <dd>{instance.loader === 'vanilla' ? 'Not used' : (installed?.fabric_loader ?? 'The newest at the first start')}</dd>
      <dt>Last played</dt>
      <dd>{instance.last_played ? timeAgo(instance.last_played) : 'Never'}</dd>
      <dt>Made</dt>
      <dd>{formatDate(new Date(instance.created_at * 1000).toISOString())}</dd>
    </dl>
    {#if shared.length > 0}
      <p class="faint small">It has the same worlds and options as {shared.map((other) => other.name).join(', ')}, because they were made before there were instances.</p>
    {/if}
    <div class="actions">
      <button class="with-icon" onclick={onedit}><Icon name="pencil" size={16} /> Edit</button>
      <button class="with-icon" onclick={() => open('game')} title="Worlds, screenshots and options"><Icon name="folder" size={16} /> Open folder</button>
      {#if !installed?.complete}
        <button class="with-icon" disabled={gameState.busy} onclick={() => gameState.run(api.installInstance(instance.id))}><Icon name="download" size={16} /> Install without playing</button>
      {:else}
        <button class="with-icon" disabled={gameState.busy} title="Check every file of Minecraft and replace damaged or missing ones" onclick={() => gameState.run(api.repairVersion(instance.version))}>
          <Icon name="shield" size={16} /> Check files
        </button>
      {/if}
      {#if newerFabric && instance.loader === 'fabric'}
        <button class="with-icon" disabled={gameState.busy} onclick={() => gameState.run(api.updateFabric(instance.version))}><Icon name="download" size={16} /> Update Fabric to {newerFabric}</button>
      {/if}
      <button class="with-icon remove" disabled={gameState.busy && gameState.status.instance === instance.id} onclick={remove}><Icon name="trash" size={16} /> Remove instance</button>
    </div>
  </aside>
</div>

<style>
  .back {
    align-self: flex-start;
    margin-bottom: -10px;
    padding-left: 6px;
  }

  header {
    display: flex;
    align-items: center;
    gap: 20px;
  }

  .title {
    min-width: 0;
    overflow-wrap: anywhere;
  }

  .page-title {
    font-size: 34px;
    line-height: 1.15;
  }

  .facts {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 7px 14px;
    margin-top: 7px;
  }

  .launch {
    display: flex;
    flex-direction: column;
    gap: 10px;
    margin-top: -14px;
  }

  .launch :global(:is(.message, .job)) {
    margin-top: 12px;
  }

  .columns {
    display: grid;
    grid-template-columns: minmax(0, 1fr) 290px;
    gap: 16px;
    align-items: start;
  }

  .box {
    display: flex;
    flex-direction: column;
    gap: 14px;
    padding: 16px 18px;
    border-radius: var(--radius-lg);
    background: var(--surface);
    border: 1px solid var(--border);
  }

  .tabs {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 8px;
  }

  .spacer {
    flex: 1;
  }

  ul {
    display: flex;
    flex-direction: column;
    gap: 4px;
    margin: 0;
    padding: 0;
    list-style: none;
  }

  li {
    display: flex;
    align-items: center;
    gap: 13px;
    padding: 9px 8px;
    border-radius: 8px;
  }

  li:hover {
    background: rgba(255, 255, 255, 0.04);
  }

  .off .about,
  .off > :global(span:first-child) {
    opacity: 0.5;
  }

  .about {
    flex: 1;
    min-width: 0;
  }

  .name {
    display: flex;
    align-items: baseline;
    gap: 9px;
  }

  .name strong,
  .name .faint,
  .text {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .name .faint,
  .text,
  .size,
  .small {
    font-size: 12.5px;
  }

  .text {
    display: block;
  }

  .update {
    max-width: 210px;
    padding: 6px 12px;
    border-color: transparent;
    font-size: 12.5px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    color: #fff;
    background: var(--fill);
  }

  .update:hover:not(:disabled) {
    background: var(--fill-hover);
  }

  .icon {
    display: inline-flex;
    padding: 7px;
  }

  .empty {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 12px;
    padding: 34px 0 30px;
  }

  .kv {
    margin: 0;
  }

  .actions {
    display: flex;
    flex-direction: column;
    gap: 7px;
  }

  .actions button {
    padding: 9px 13px;
    text-align: left;
  }

  .remove {
    color: var(--danger);
  }

  @media (max-width: 1060px) {
    .columns {
      grid-template-columns: minmax(0, 1fr) 240px;
    }
  }
</style>

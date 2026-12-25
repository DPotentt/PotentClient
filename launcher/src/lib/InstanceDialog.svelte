<script lang="ts">
  // Makes a new instance, or changes one.
  import { untrack } from 'svelte';
  import { errorMessage } from './api';
  import Dialog from './Dialog.svelte';
  import { gib } from './format';
  import MemoryPicker from './MemoryPicker.svelte';
  import { appState, catalogState, gameState, instancesState, plain, settingsState } from './state.svelte';
  import type { Choices, Instance } from './types';
  import { modSupports, newestWithMod, type Variant, variantOf } from './variant';

  let {
    open,
    instance = null,
    onclose,
    ondone,
  }: { open: boolean; instance?: Instance | null; onclose: () => void; ondone: (id: string) => void } = $props();

  let choices = $state<Choices | null>(null);
  let problem = $state<string | null>(null);
  let working = $state(false);

  const catalog = $derived(catalogState.data);
  const view = $derived(settingsState.view);
  const snapshots = $derived(view?.settings.game.show_snapshots ?? false);
  const versions = $derived(
    (catalog?.versions ?? []).filter((v) => v.supported && (v.kind === 'release' || snapshots || v.id === choices?.version)),
  );
  const entry = $derived(catalog?.versions.find((v) => v.id === choices?.version));
  const variant = $derived(choices ? variantOf(choices, appState.data) : 'potent');
  const maxMemory = $derived(Math.max(1024, Math.min(65536, (view?.total_memory_mb ?? 65536) - 1024)));
  const recommended = $derived(view?.recommended_memory_mb ?? 2048);
  const automaticName = $derived(`Minecraft ${choices?.version ?? ''}`.trim());

  $effect(() => {
    if (!open) return;
    untrack(() => {
      problem = null;
      const version = newestWithMod(appState.data) ?? catalog?.latest_release ?? '';
      choices = instance
        ? (({ name, version, loader, client_mod, memory_mb, window }) => ({ name, version, loader, client_mod, memory_mb, window }))(plain(instance))
        : { name: '', version, loader: 'fabric', client_mod: true, memory_mb: null, window: null };
    });
  });
  // The version list may come after the dialog.
  $effect(() => {
    if (choices && !choices.version && catalog) choices.version = catalog.latest_release;
  });

  function choose(next: Variant) {
    if (!choices) return;
    choices.loader = next === 'vanilla' ? 'vanilla' : 'fabric';
    choices.client_mod = next === 'potent';
  }

  async function submit(event: SubmitEvent) {
    event.preventDefault();
    if (!choices) return;
    const wanted = plain(choices);
    wanted.name = wanted.name.trim() || automaticName;
    working = true;
    problem = null;
    try {
      let id = instance?.id;
      if (id) await instancesState.edit(id, wanted);
      else id = (await instancesState.create(wanted)).id;
      ondone(id);
    } catch (e) {
      problem = errorMessage(e);
    } finally {
      working = false;
    }
  }

  const variants: { id: Variant; label: string; text: string }[] = [
    { id: 'potent', label: 'Potent Client', text: 'Our menus, HUD and renderer, and room for Fabric mods' },
    { id: 'fabric', label: 'Fabric', text: 'Only your own mods' },
    { id: 'vanilla', label: 'Vanilla', text: 'As it comes from Mojang, without mods' },
  ];
</script>

<Dialog {open} title={instance ? 'Edit instance' : 'New instance'} width={560} {onclose}>
  {#if choices}
    <form onsubmit={submit}>
      <label class="field">
        <span>Name</span>
        <input type="text" maxlength="48" placeholder={automaticName} bind:value={choices.name} />
      </label>

      <div class="field">
        <div class="line">
          <label for="instance-version">Minecraft version</label>
          <label class="check">
            <input
              type="checkbox"
              checked={snapshots}
              onchange={(e) => {
                const show = e.currentTarget.checked;
                settingsState.update((s) => (s.game.show_snapshots = show)).catch((e) => (problem = errorMessage(e)));
              }}
            /> Show snapshots
          </label>
        </div>
        <select id="instance-version" bind:value={choices.version} disabled={!catalog}>
          {#if !versions.some((v) => v.id === choices?.version)}<option value={choices.version}>{choices.version}</option>{/if}
          {#each versions as v (v.id)}
            <option value={v.id}>{v.id}{v.id === catalog?.latest_release ? ' (latest release)' : v.kind === 'release' ? '' : ' (snapshot)'}</option>
          {/each}
        </select>
        {#if catalogState.status === 'error'}
          <p class="problem">The version list could not be loaded: {catalogState.error}
            <button type="button" onclick={() => catalogState.load(true)}>Retry</button></p>
        {/if}
      </div>

      <fieldset class="field">
        <legend>Play with</legend>
        <div class="variants">
          {#each variants as v (v.id)}
            {const missing = $derived(v.id === 'potent' && !modSupports(appState.data, choices.version))}
            <button type="button" class={{ active: variant === v.id }} aria-pressed={variant === v.id} disabled={missing} onclick={() => choose(v.id)}>
              <strong>{v.label}</strong>
              <span>{missing ? `Not made for ${choices.version} yet` : v.text}</span>
            </button>
          {/each}
        </div>
        {#if choices.loader === 'fabric' && entry?.fabric === false}
          <p class="problem">Fabric doesn't support {choices.version} yet. Pick another version, or Vanilla.</p>
        {/if}
      </fieldset>

      <div class="field own">
        <div class="line">
          <div>
            <span class="name">Memory (RAM)</span>
            <p class="muted">{choices.memory_mb === null ? `Up to ${gib(view?.effective_memory_mb ?? recommended)}, as in the settings` : `The game may use up to ${gib(choices.memory_mb)}`}</p>
          </div>
          <div class="segmented">
            <button type="button" class={{ active: choices.memory_mb === null }} onclick={() => (choices!.memory_mb = null)}>As in the settings</button>
            <button type="button" class={{ active: choices.memory_mb !== null }} onclick={() => (choices!.memory_mb ??= view?.effective_memory_mb ?? recommended)}>My own</button>
          </div>
        </div>
        {#if choices.memory_mb !== null}
          <MemoryPicker bind:value={() => choices!.memory_mb ?? 0, (mb) => (choices!.memory_mb = mb)} max={maxMemory} {recommended} />
        {/if}
      </div>

      <div class="field own">
        <div class="line">
          <div>
            <span class="name">Window</span>
            {#if !choices.window}<p class="muted">{view?.settings.display.fullscreen ? 'Fullscreen' : `${view?.settings.display.width}×${view?.settings.display.height}`}, as in the settings</p>{/if}
          </div>
          <div class="segmented">
            <button type="button" class={{ active: choices.window === null }} onclick={() => (choices!.window = null)}>As in the settings</button>
            <button type="button" class={{ active: choices.window !== null }} onclick={() => view && (choices!.window ??= plain(view.settings.display))}>My own</button>
          </div>
        </div>
        {#if choices.window}
          <div class="window">
            <input type="number" min="640" bind:value={choices.window.width} aria-label="Width" /> ×
            <input type="number" min="480" bind:value={choices.window.height} aria-label="Height" />
            <label class="check"><input type="checkbox" bind:checked={choices.window.fullscreen} /> Fullscreen</label>
          </div>
        {/if}
      </div>

      {#if instance && instance.version !== choices.version}
        <p class="note warn">
          Worlds that were opened in a newer version can break in an older one. Mods are kept for each version, so the new one starts
          without yours.
        </p>
      {/if}
      {#if problem}<p class="note bad" role="alert">{problem}</p>{/if}

      <div class="actions">
        <button type="button" onclick={onclose}>Cancel</button>
        <button
          class="primary"
          disabled={working || !choices.version || (choices.loader === 'fabric' && entry?.fabric === false) || (!!instance && gameState.busy && gameState.status.instance === instance.id)}
        >
          {instance ? 'Save' : 'Create instance'}
        </button>
      </div>
    </form>
  {/if}
</Dialog>

<style>
  form {
    display: flex;
    flex-direction: column;
    gap: 16px;
    min-height: 0;
    margin: 0 -24px -20px;
    padding: 2px 24px 20px;
    overflow-y: auto;
  }

  .field {
    display: flex;
    flex-direction: column;
    gap: 7px;
    margin: 0;
    padding: 0;
    border: none;
  }

  .field > span,
  legend,
  .line > label:first-child,
  .name {
    font-weight: 700;
    font-size: 13.5px;
  }

  legend {
    padding: 0 0 7px;
  }

  input[type='text'],
  select {
    height: 40px;
  }

  .line {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 14px;
  }

  .line p {
    font-size: 12.5px;
  }

  .check {
    display: inline-flex;
    align-items: center;
    gap: 7px;
    font-size: 13px;
    color: var(--muted);
  }

  .variants {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: 9px;
  }

  .variants button {
    display: flex;
    flex-direction: column;
    gap: 3px;
    padding: 10px 12px;
    text-align: left;
    border-radius: 8px;
  }

  .variants button.active {
    border-color: var(--accent);
    background: var(--accent-soft);
  }

  .variants span {
    font-size: 12px;
    line-height: 1.35;
    color: var(--muted);
  }

  .own {
    padding: 12px 14px;
    border-radius: 8px;
    background: rgba(255, 255, 255, 0.035);
    border: 1px solid var(--border);
  }

  .window {
    display: flex;
    align-items: center;
    gap: 9px;
  }

  .window input[type='number'] {
    width: 92px;
  }

  .window .check {
    margin-left: 10px;
  }

  .problem {
    font-size: 12.5px;
    color: var(--warn);
  }

  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 9px;
  }

  .actions .primary {
    padding: 9px 20px;
  }
</style>

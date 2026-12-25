<script lang="ts">
  import Dialog from './Dialog.svelte';
  import { fileSize } from './format';
  import ProgressBar from './ProgressBar.svelte';
  import { appState } from './state.svelte';
  import { updateState } from './updates.svelte';

  const found = $derived(updateState.found);
  const loaded = $derived(updateState.done >= 1);
  const label = $derived(loaded ? 'Putting it in place…' : `Downloading… ${Math.floor(updateState.done * 100)}%`);
</script>

<Dialog open={updateState.dialogOpen && found !== null} title="Potent Client {found?.version ?? ''}" width={500} onclose={() => (updateState.dialogOpen = false)}>
  {#if found}
    <p class="muted">You have {appState.data?.launcher_version}. The new version is a download of {fileSize(found.size_bytes)}. Worlds, mods, settings and accounts stay as they are.</p>
    {#if found.notes}<p class="notes">{found.notes}</p>{/if}
    {#if updateState.error}<p class="error" role="alert">{updateState.error}</p>{/if}
    {#if updateState.phase === 'installing'}
      <p>{label}</p>
      <ProgressBar value={loaded ? null : updateState.done} {label} />
      {#if found.package === 'deb'}<p class="muted">Your system asks for your password, because the launcher was installed as a package.</p>{/if}
    {:else if updateState.phase === 'ready'}
      <p>The new version is in place. It runs as soon as the launcher starts again. A running game isn't interrupted.</p>
      <div class="actions">
        <button onclick={() => (updateState.dialogOpen = false)}>Later</button>
        <button class="primary" onclick={() => updateState.restart()}>Restart now</button>
      </div>
    {:else}
      <div class="actions">
        <button onclick={() => (updateState.dialogOpen = false)}>Later</button>
        <button class="primary" onclick={() => updateState.install()}>{updateState.error ? 'Try again' : 'Update'}</button>
      </div>
    {/if}
  {/if}
</Dialog>

<style>
  .notes {
    max-height: 240px;
    overflow-y: auto;
    padding: 12px 14px;
    border-radius: 8px;
    white-space: pre-line;
    background: rgba(255, 255, 255, 0.04);
  }

  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 9px;
  }
</style>

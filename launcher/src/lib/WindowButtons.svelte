<script lang="ts">
  // Minimise, maximise and close, because the window has no frame of the system's.
  import Icon from './Icon.svelte';
  import { ownWindow } from './window.svelte';
</script>

<div class="window-buttons">
  <button onclick={ownWindow.minimize} title="Minimise" aria-label="Minimise" tabindex="-1"><Icon name="minimize" size={18} /></button>
  <button
    onclick={ownWindow.toggleMaximize}
    title={ownWindow.maximized ? 'Restore' : 'Maximise'}
    aria-label={ownWindow.maximized ? 'Restore' : 'Maximise'}
    tabindex="-1"><Icon name={ownWindow.maximized ? 'restore' : 'maximize'} size={17} /></button
  >
  <button class="close" onclick={ownWindow.close} title="Close" aria-label="Close" tabindex="-1"><Icon name="close" size={18} /></button>
</div>

<style>
  .window-buttons {
    display: flex;
    flex-shrink: 0;
    gap: 2px;
  }

  button {
    display: grid;
    place-items: center;
    width: 34px;
    height: 34px;
    padding: 0;
    border: none;
    border-radius: 8px;
    color: var(--muted);
    background: transparent;
    transition:
      color 0.12s,
      background 0.12s;
  }

  button:hover {
    color: #fff;
    background: var(--surface-3);
  }

  button.close:hover {
    background: #d9365f;
  }
</style>

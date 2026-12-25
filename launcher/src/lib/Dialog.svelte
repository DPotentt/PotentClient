<script lang="ts">
  import type { Snippet } from 'svelte';
  import Icon from './Icon.svelte';
  import WindowButtons from './WindowButtons.svelte';

  let {
    open,
    title,
    width = 480,
    onclose,
    children,
  }: { open: boolean; title: string; width?: number; onclose: () => void; children: Snippet } = $props();

  let dialog = $state<HTMLDialogElement>();
  const uid = $props.id();

  $effect(() => {
    if (!dialog) return;
    if (open && !dialog.open) dialog.showModal();
    else if (!open && dialog.open) dialog.close();
  });
</script>

<dialog bind:this={dialog} {onclose} aria-labelledby={uid} style="--width:{width}px">
  <header>
    <h2 id={uid}>{title}</h2>
    <button class="ghost icon" onclick={() => dialog?.close()} aria-label="Close" title="Close"><Icon name="close" /></button>
  </header>
  {#if open}{@render children()}{/if}
  <!-- Nothing below a dialog can be pressed, but the window can always be closed. -->
  <div class="window"><WindowButtons /></div>
</dialog>

<style>
  dialog {
    width: min(var(--width), calc(100vw - 48px));
    max-height: calc(100vh - 48px);
    padding: 22px 24px 20px;
    border: 1px solid var(--border-strong);
    border-radius: 12px;
    color: var(--text);
    background: var(--surface);
  }

  dialog[open] {
    display: flex;
    flex-direction: column;
    gap: 16px;
    animation: open 0.22s var(--ease);
  }

  dialog::backdrop {
    background: rgba(8, 5, 15, 0.78);
  }

  @keyframes open {
    from {
      opacity: 0;
      transform: translateY(10px) scale(0.985);
    }
  }

  .window {
    position: fixed;
    top: 16px;
    right: 14px;
  }

  header {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  h2 {
    font-size: 25px;
    font-weight: 700;
    letter-spacing: -0.01em;
  }

  .icon {
    display: inline-flex;
    padding: 6px;
    margin-right: -6px;
  }
</style>

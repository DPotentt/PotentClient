<script lang="ts">
  // A crash report. The player reads what is in it before copying it. Nothing is sent.
  import { api, errorMessage } from './api';
  import Dialog from './Dialog.svelte';
  import Icon from './Icon.svelte';

  let { open, onclose }: { open: boolean; onclose: () => void } = $props();

  let text = $state<string | null>(null);
  let error = $state<string | null>(null);
  let copied = $state(false);

  $effect(() => {
    if (!open) return;
    text = null;
    error = null;
    copied = false;
    api.crashReport().then(
      (report) => (text = report),
      (e: unknown) => (error = errorMessage(e)),
    );
  });

  async function copy() {
    try {
      await navigator.clipboard.writeText(text ?? '');
      copied = true;
    } catch (e) {
      error = `It could not be copied: ${errorMessage(e)}`;
    }
  }
</script>

<Dialog {open} title="Crash report" width={820} {onclose}>
  <p class="muted">
    For whoever helps you. This is all of it, and nothing is sent anywhere: you decide who gets it. Your names, folders, servers and the chat
    were taken out. Have a look at it anyway, because mods can write anything into the log.
  </p>
  {#if error}<p class="error" role="alert">{error}</p>{/if}
  {#if text === null && !error}
    <p class="muted">Collecting…</p>
  {:else if text !== null}
    <!-- svelte-ignore a11y_no_noninteractive_tabindex (so that the keyboard can scroll it) -->
    <pre tabindex="0">{text}</pre>
    <div class="actions">
      <button onclick={onclose}>Close</button>
      <button class="primary" onclick={copy}><Icon name={copied ? 'check' : 'copy'} size={16} /> {copied ? 'Copied' : 'Copy'}</button>
    </div>
  {/if}
</Dialog>

<style>
  pre {
    flex: 1;
    min-height: 160px;
    max-height: 52vh;
    overflow: auto;
    padding: 12px 14px;
    border-radius: 8px;
    font-size: 12px;
    line-height: 1.5;
    white-space: pre-wrap;
    overflow-wrap: anywhere;
    user-select: text;
    background: #0d0916;
  }

  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 9px;
  }

  .primary {
    display: inline-flex;
    align-items: center;
    gap: 7px;
  }
</style>

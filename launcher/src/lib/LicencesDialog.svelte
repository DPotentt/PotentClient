<script lang="ts">
  // The work of others inside the launcher. The list is made by tools/licences.py.
  import { api, errorMessage } from './api';
  import Dialog from './Dialog.svelte';
  import type { Licences } from './types';

  let { open, onclose }: { open: boolean; onclose: () => void } = $props();

  let licences = $state.raw<Licences | null>(null);
  let error = $state<string | null>(null);
  let shown = $state<number | null>(null);

  $effect(() => {
    if (!open || licences) return;
    api.licences().then(
      (all) => (licences = all),
      (e: unknown) => (error = errorMessage(e)),
    );
  });
</script>

<Dialog {open} title="Libraries inside" width={680} {onclose}>
  <p class="muted">Potent Client is built with the work of many people. Thank you! Those of the client mod are listed in its own file.</p>
  {#if error}<p class="error" role="alert">{error}</p>{/if}
  {#if licences}
    <ul>
      {#each licences.libraries as library, i (`${library.name} ${library.version}`)}
        <li>
          <button class="ghost" aria-expanded={shown === i} disabled={library.texts.length === 0} onclick={() => (shown = shown === i ? null : i)}>
            <strong>{library.name}</strong> <span class="muted">{library.version}</span>
            <span class="licence">{library.licence}</span>
          </button>
          {#if shown === i}
            <p class="link">{library.link}</p>
            {#each library.texts as text (text)}<pre>{licences.texts[text]}</pre>{/each}
          {/if}
        </li>
      {/each}
    </ul>
  {/if}
</Dialog>

<style>
  ul {
    flex: 1;
    max-height: 56vh;
    overflow-y: auto;
    margin: 0;
    padding: 0 4px 0 0;
    list-style: none;
  }

  li button {
    width: 100%;
    display: flex;
    align-items: baseline;
    gap: 8px;
    padding: 7px 9px;
    text-align: left;
  }

  li button:disabled {
    opacity: 1;
    cursor: default;
  }

  .licence {
    margin-left: auto;
    font-size: 12px;
    text-align: right;
    color: var(--muted);
  }

  .link {
    padding: 2px 9px 8px;
    font-size: 12.5px;
    user-select: text;
    color: var(--accent-bright);
  }

  pre {
    margin: 0 9px 10px;
    padding: 10px 12px;
    border-radius: 7px;
    font-size: 11.5px;
    white-space: pre-wrap;
    overflow-wrap: anywhere;
    background: #0d0916;
  }
</style>

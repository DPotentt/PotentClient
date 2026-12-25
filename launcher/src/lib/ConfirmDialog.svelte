<script lang="ts">
  import Dialog from './Dialog.svelte';
  import { confirmState } from './state.svelte';

  const question = $derived(confirmState.question);
</script>

<Dialog open={question !== null} title={question?.title ?? ''} width={430} onclose={() => confirmState.answer(false)}>
  <p class="muted">{question?.text}</p>
  <div class="actions">
    <button onclick={() => confirmState.answer(false)}>Cancel</button>
    <button class="remove" onclick={() => confirmState.answer(true)}>{question?.action}</button>
  </div>
</Dialog>

<style>
  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 9px;
  }

  .remove {
    font-weight: 700;
    color: #fff;
    border-color: transparent;
    background: #dc2626;
  }

  .remove:hover:not(:disabled) {
    background: #ef4444;
  }
</style>

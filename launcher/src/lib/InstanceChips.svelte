<script lang="ts">
  import { appState } from './state.svelte';
  import type { Instance } from './types';
  import { VARIANT_NAMES, variantOf } from './variant';

  let { instance }: { instance: Instance } = $props();
  const variant = $derived(variantOf(instance, appState.data));
</script>

<span class="chips">
  <span class="chip">{instance.version}</span>
  {#if appState.data}<span class={['chip', { main: variant === 'potent' }]}>{VARIANT_NAMES[variant]}</span>{/if}
</span>

<style>
  .chips {
    display: inline-flex;
    flex-wrap: wrap;
    gap: 6px;
  }
</style>

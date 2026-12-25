<script lang="ts">
  // The system's window for choosing a picture. It has nothing to see of its own.
  import { plusState } from './plus.svelte';
  import type { Place } from './types';

  let { onchosen }: { onchosen?: (place: Place) => void } = $props();
  let field: HTMLInputElement;
  let place: Place = 'launcher';

  export function choose(which: Place) {
    place = which;
    field.click();
  }

  async function chosen() {
    const file = field.files?.[0];
    // So that the same file can be chosen again.
    field.value = '';
    if (file && (await plusState.setPicture(place, file))) onchosen?.(place);
  }
</script>

<input bind:this={field} type="file" accept="image/*" hidden onchange={chosen} />

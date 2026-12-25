<script lang="ts">
  // How much memory: a slider and a number for the same value.
  import { gib } from './format';

  let { value = $bindable(), max, recommended, invalid = false }: { value: number; max: number; recommended: number; invalid?: boolean } = $props();
</script>

<div class="picker">
  <div class="slide">
    <input type="range" min="1024" {max} step="256" bind:value aria-label="Memory in MiB" />
    <div class="ends faint">
      <span>1 GiB</span>
      <button type="button" onclick={() => (value = recommended)}>Recommended: {gib(recommended)}</button>
      <span>{gib(max)}</span>
    </div>
  </div>
  <input type="number" min="1024" {max} step="256" bind:value aria-label="Memory in MiB" aria-invalid={invalid} />
  <span class="muted">MiB</span>
</div>

<style>
  .picker {
    display: flex;
    align-items: flex-start;
    gap: 12px;
  }

  .slide {
    flex: 1;
  }

  input[type='range'] {
    width: 100%;
    margin: 9px 0 3px;
  }

  input[type='number'] {
    width: 92px;
  }

  .picker > .muted {
    margin-top: 8px;
  }

  .ends {
    display: flex;
    justify-content: space-between;
    font-size: 11.5px;
  }

  button {
    padding: 0;
    border: none;
    background: none !important;
    color: var(--accent-bright);
  }
</style>

<script lang="ts">
  import Icon from './Icon.svelte';
  import { modulesState } from './modules.svelte';
  import Switch from './Switch.svelte';
  import type { ModuleOption, ModuleValue, ModuleView } from './types';

  let { module }: { module: ModuleView } = $props();

  const set = (option: ModuleOption, value: ModuleValue) => modulesState.set(module.id, option.id, value);
  /** A colour may have its opacity in front, which the colour picker doesn't know. */
  const plain = (colour: string) => `#${colour.slice(-6)}`;
  const withOpacity = (old: string, picked: string) => (old.length === 9 ? old.slice(0, 3) + picked.slice(1) : picked).toUpperCase();
</script>

<div class="options">
  {#each module.options as option (option.id)}
    {const value = $derived(modulesState.value(module, option.id, option.start))}
    <div class="option">
      <span class="name">{option.name}</span>
      {#if value !== option.start}
        <button class="ghost reset" onclick={() => modulesState.reset(module.id, option.id)} title="As it was at first" aria-label="Reset {option.name}">
          <Icon name="undo" size={17} />
        </button>
      {/if}
      {#if option.type === 'color'}
        <label class="colour">
          <input
            type="color"
            aria-label={option.name}
            value={plain(String(value))}
            oninput={(e) => set(option, withOpacity(String(value), e.currentTarget.value))}
          />
          <span class="mono">{plain(String(value)).toUpperCase()}</span>
        </label>
      {:else if option.type === 'number'}
        <div class="number">
          <input
            type="range"
            aria-label={option.name}
            min={option.from}
            max={option.to}
            step={option.step ?? 'any'}
            value={Number(value)}
            oninput={(e) => set(option, e.currentTarget.valueAsNumber)}
          />
          <span class="mono">{Number(Number(value).toFixed(2))}</span>
        </div>
      {:else if option.type === 'switch'}
        <Switch label={option.name} checked={value === true} onchange={(on) => set(option, on)} />
      {:else if option.type === 'choice'}
        <select aria-label={option.name} value={String(value)} onchange={(e) => set(option, e.currentTarget.value)}>
          {#each option.choices as choice (choice)}<option value={choice}>{choice}</option>{/each}
        </select>
      {:else}
        <input type="text" aria-label={option.name} maxlength="100" value={String(value)} oninput={(e) => set(option, e.currentTarget.value)} />
      {/if}
    </div>
  {/each}
</div>

<style>
  .option {
    display: flex;
    align-items: center;
    gap: 10px;
    min-height: 50px;
    padding: 7px 0;
    border-top: 1px solid var(--border);
  }

  .option:first-child {
    border-top: none;
  }

  .name {
    flex: 1;
    min-width: 0;
    font-weight: 700;
    overflow-wrap: anywhere;
  }

  .reset {
    padding: 6px;
  }

  .colour,
  .number {
    display: flex;
    align-items: center;
    gap: 10px;
  }

  input[type='color'] {
    width: 42px;
    height: 28px;
    padding: 2px;
    border: 1px solid var(--border-strong);
    border-radius: var(--radius-sm);
    background: var(--bg);
    cursor: pointer;
  }

  input[type='range'] {
    width: 170px;
  }

  .number .mono {
    min-width: 34px;
    text-align: right;
  }

  input[type='text'] {
    width: 220px;
  }
</style>

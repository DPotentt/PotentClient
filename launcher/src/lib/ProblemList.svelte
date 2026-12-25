<script lang="ts">
  // What is wrong with the mods of an instance, with a button for what helps.
  import type { InstanceContent } from './content.svelte';
  import Icon from './Icon.svelte';
  import type { ContentFix, ContentProblem } from './types';

  let { content, onsearch }: { content: InstanceContent; onsearch: (text: string) => void } = $props();

  let all = $state(false);
  const FEW = 4;
  const stops = $derived(content.problems.filter((problem) => problem.level === 'stops').length);
  const shown = $derived(all ? content.problems : content.problems.slice(0, FEW));

  function label(fix: ContentFix, problem: ContentProblem): string {
    if (fix.kind === 'search') return `Find ${fix.text}`;
    if (fix.kind === 'install') return content.working.has('install') ? 'Downloading…' : `Add ${fix.name}`;
    const which = problem.fixes.length > 1 || fix.kind === 'switch_on' ? ` ${fix.name}` : '';
    return fix.kind === 'switch_on' ? `Switch on${which}` : `Switch off${which}`;
  }

  function help(fix: ContentFix) {
    if (fix.kind === 'search') onsearch(fix.text);
    else void content.fix(fix);
  }
</script>

{#if content.problems.length > 0}
  <div class={['problems', { stops: stops > 0 }]} role="status">
    {#if stops > 0}
      <strong>{stops === 1 ? 'One thing keeps' : `${stops} things keep`} the game from starting</strong>
    {/if}
    {#each shown as problem (problem.text)}
      <div class={['problem', problem.level]}>
        <span class="sign"><Icon name={problem.level === 'info' ? 'info' : 'alert'} size={16} /></span>
        <span class="text">{problem.text}</span>
        <span class="fixes">
          {#if problem.level !== 'info'}
            {#each problem.fixes.slice(0, 3) as fix, i (i)}
              <button disabled={content.working.size > 0} onclick={() => help(fix)}>{label(fix, problem)}</button>
            {/each}
          {/if}
        </span>
      </div>
    {/each}
    {#if content.problems.length > FEW}
      <button class="ghost more" onclick={() => (all = !all)}>{all ? 'Show fewer' : `Show ${content.problems.length - FEW} more`}</button>
    {/if}
  </div>
{/if}

<style>
  .problems {
    display: flex;
    flex-direction: column;
    gap: 9px;
    padding: 12px 14px;
    border-radius: 10px;
    background: var(--surface-2);
    border: 1px solid var(--border);
    font-size: 13.5px;
  }

  .stops {
    border-color: color-mix(in srgb, var(--danger) 45%, transparent);
  }

  .problem {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 6px 10px;
  }

  .sign {
    display: inline-flex;
    color: var(--muted);
  }

  .stops > .sign {
    color: var(--danger);
  }

  .careful > .sign {
    color: var(--warn);
  }

  .problem.stops {
    border: none;
  }

  .text {
    flex: 1 1 260px;
    min-width: 0;
    overflow-wrap: anywhere;
  }

  .info .text {
    color: var(--muted);
  }

  .fixes {
    display: inline-flex;
    flex-wrap: wrap;
    gap: 6px;
  }

  .fixes button {
    max-width: 230px;
    padding: 5px 11px;
    font-size: 12.5px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .more {
    align-self: flex-start;
    padding: 4px 8px;
    font-size: 12.5px;
  }
</style>

<script lang="ts">
  // The window with the game's log. It reads on while the game writes, and shows older logs too.
  import { onMount, tick } from 'svelte';
  import { api, errorMessage, watchGame } from './lib/api';
  import { formatDate } from './lib/format';
  import Icon from './lib/Icon.svelte';
  import { type Line, parse } from './lib/logLines';
  import Logo from './lib/Logo.svelte';
  import WindowButtons from './lib/WindowButtons.svelte';
  import type { GameStatus, Instance, LogFile } from './lib/types';

  /** More lines than anyone reads would only make the window slow. The file has all of them. */
  const MOST_LINES = 6000;
  const POLL_MS = 500;

  let status = $state.raw<GameStatus | null>(null);
  let instances = $state.raw<Instance[]>([]);
  let logs = $state.raw<LogFile[]>([]);
  /** The log that is shown. Null follows the newest one. */
  let chosen = $state<string | null>(null);
  let lines = $state.raw<Line[]>([]);
  let cut = $state(false);
  let error = $state<string | null>(null);
  let text = $state('');
  let level = $state<'all' | 'warn' | 'error'>('all');
  let follow = $state(true);
  let copied = $state(false);
  let box = $state<HTMLElement>();
  let next: number | null = null;
  let reading = '';

  const running = $derived(status?.activity.state === 'running');
  const name = $derived(chosen ?? logs[0]?.name ?? null);
  const isLive = $derived(running && name !== null && name === logs[0]?.name);
  const title = $derived.by(() => {
    if (!isLive || status?.activity.state !== 'running') return null;
    return instances.find((i) => i.id === status?.instance)?.name ?? `Minecraft ${status.activity.version}`;
  });
  const shown = $derived.by(() => {
    const wanted = text.trim().toLowerCase();
    if (!wanted && level === 'all') return lines;
    return lines.filter(
      (line) =>
        (level === 'all' || line.level === 'error' || (level === 'warn' && line.level === 'warn')) &&
        (!wanted || line.text.toLowerCase().includes(wanted)),
    );
  });
  const amount = $derived({
    warn: lines.filter((line) => line.first && line.level === 'warn').length,
    error: lines.filter((line) => line.first && line.level === 'error').length,
  });

  /** "2026-12-24_07-10-03.log", in UTC → the local date and time. */
  function label(log: string): string {
    const parts = /^(\d{4}-\d{2}-\d{2})_(\d{2})-(\d{2})-(\d{2})/.exec(log);
    if (!parts) return log;
    const date = new Date(`${parts[1]}T${parts[2]}:${parts[3]}:${parts[4]}Z`);
    return `${formatDate(date.toISOString())}, ${date.toLocaleTimeString()}`;
  }

  async function read() {
    try {
      const log = name;
      if (log !== reading) {
        reading = log ?? '';
        [lines, next, cut] = [[], null, false];
      }
      if (!log) return;
      for (let more = true; more; ) {
        const part = await api.readLog(log, next);
        if (log !== name) return;
        next = part.next;
        more = part.more;
        if (part.skipped) cut = true;
        if (part.text) {
          const all = [...lines, ...parse(part.text, lines.at(-1))];
          if (all.length > MOST_LINES) cut = true;
          lines = all.slice(-MOST_LINES);
          await tick();
          if (follow) box?.scrollTo({ top: box.scrollHeight });
        }
      }
      error = null;
    } catch (e) {
      error = errorMessage(e);
    }
  }

  async function loadLogs() {
    [logs, instances] = await Promise.all([api.logs(), api.instances()]).catch((e) => {
      error = errorMessage(e);
      return [logs, instances] as [LogFile[], Instance[]];
    });
  }

  onMount(() => {
    let stopped = false;
    let known = '';
    void watchGame((now) => {
      status = now;
      // Only another state brings another log; downloads report many times a second.
      const state = `${now.activity.state} ${now.activity.state === 'running' ? now.activity.started_at : ''}`;
      if (state === known) return;
      // A game that starts is what one wants to see.
      if (now.activity.state === 'running') chosen = null;
      known = state;
      void loadLogs();
    }).catch((e) => (error = errorMessage(e)));
    const poll = async () => {
      if (!document.hidden) await read();
      if (!stopped) setTimeout(poll, POLL_MS);
    };
    void loadLogs().then(poll);
    return () => (stopped = true);
  });

  /** Scrolling up stops at what one wants to read; back at the end, it goes on. */
  function scrolled() {
    if (box) follow = box.scrollHeight - box.scrollTop - box.clientHeight < 40;
  }

  $effect(() => {
    void shown;
    if (follow) void tick().then(() => box?.scrollTo({ top: box.scrollHeight }));
  });

  async function copy() {
    try {
      await navigator.clipboard.writeText(shown.map((line) => line.text).join('\n'));
      copied = true;
      setTimeout(() => (copied = false), 1500);
    } catch (e) {
      error = `Copying failed: ${errorMessage(e)}`;
    }
  }

  const attempt = (work: Promise<void>) => work.catch((e) => (error = errorMessage(e)));
</script>

<div class="console">
  <header data-tauri-drag-region>
    <Logo size={26} />
    <strong class="title" data-tauri-drag-region>{title ?? 'Console'}</strong>
    {#if isLive}<span class="chip main">Running</span>{/if}
    <span class="spacer" data-tauri-drag-region></span>
    {#if logs.length > 0}
      <select value={chosen ?? logs[0]?.name} onchange={(e) => (chosen = e.currentTarget.value === logs[0]?.name ? null : e.currentTarget.value)} aria-label="Log">
        {#each logs as log, i (log.name)}<option value={log.name}>{i === 0 ? (running ? 'This game' : 'Last game') : 'Game of'} · {label(log.name)}</option>{/each}
      </select>
    {/if}
    {#if isLive && status?.activity.state === 'running'}
      {#if status.activity.closing}
        <button class="stop" onclick={() => attempt(api.stopGame(true))}>Force quit</button>
      {:else}
        <button class="with-icon" onclick={() => attempt(api.stopGame(false))}><Icon name="stop" size={14} /> Stop</button>
      {/if}
    {/if}
    <WindowButtons />
  </header>

  <div class="tools">
    <div class="segmented">
      <button class={{ active: level === 'all' }} onclick={() => (level = 'all')}>Everything</button>
      <button class={{ active: level === 'warn' }} onclick={() => (level = 'warn')}>Warnings {amount.warn || ''}</button>
      <button class={{ active: level === 'error' }} onclick={() => (level = 'error')}>Errors {amount.error || ''}</button>
    </div>
    <label class="search">
      <Icon name="search" size={15} />
      <input type="text" placeholder="Search the log" bind:value={text} aria-label="Search the log" />
    </label>
    <button class="with-icon" onclick={copy} disabled={shown.length === 0}><Icon name={copied ? 'check' : 'copy'} size={15} /> {copied ? 'Copied' : 'Copy'}</button>
    <button class="with-icon" onclick={() => attempt(api.openFolder('game_logs'))}><Icon name="folder" size={15} /> Folder</button>
  </div>

  {#if error}<p class="note bad">{error}</p>{/if}

  <div class="log" bind:this={box} onscroll={scrolled} role="log">
    {#if cut && shown === lines}<p class="faint">Only the end is shown here. The file in the folder has everything.</p>{/if}
    {#each shown as line (line.id)}<div class={line.level}>{line.text || ' '}</div>{/each}
    {#if lines.length === 0 && !error}
      <p class="empty">{logs.length === 0 ? "Start a game, and what it says shows up here." : 'Nothing has been written yet.'}</p>
    {:else if shown.length === 0}
      <p class="empty">No line fits.</p>
    {/if}
  </div>
  {#if !follow}
    <button class="primary down with-icon" onclick={() => { follow = true; box?.scrollTo({ top: box.scrollHeight }); }}><Icon name="download" size={15} /> To the end</button>
  {/if}
</div>

<style>
  .console {
    position: relative;
    height: 100%;
    display: flex;
    flex-direction: column;
    gap: 10px;
    padding: 12px 14px 14px;
    background: var(--bg);
    box-shadow: inset 0 0 0 1px #3a2c55;
  }

  header,
  .tools {
    display: flex;
    align-items: center;
    gap: 10px;
  }

  .title {
    font-size: 16px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .spacer {
    flex: 1;
  }

  select {
    min-width: 0;
    height: 34px;
  }

  header > button,
  .tools > button {
    height: 34px;
    flex-shrink: 0;
  }

  .segmented button {
    white-space: nowrap;
  }

  .search {
    position: relative;
    flex: 1;
    min-width: 90px;
  }

  .search :global(svg) {
    position: absolute;
    left: 10px;
    top: 10px;
    color: var(--muted);
  }

  .search input {
    width: 100%;
    height: 34px;
    padding-left: 32px;
  }

  .stop {
    color: var(--danger);
    border-color: rgba(248, 113, 113, 0.4);
  }

  .log {
    flex: 1;
    min-height: 0;
    overflow: auto;
    padding: 10px 12px;
    border-radius: 13px;
    border: 1px solid var(--border-strong);
    background: #060509;
    font-family: var(--mono);
    font-size: 12.5px;
    line-height: 1.5;
    -webkit-user-select: text;
    user-select: text;
  }

  .log div {
    white-space: pre-wrap;
    overflow-wrap: anywhere;
    color: #d9d4e6;
    /* Lines out of sight cost nothing. */
    content-visibility: auto;
    contain-intrinsic-size: auto 19px;
  }

  .log .warn {
    color: var(--warn);
  }

  .log .error {
    color: var(--danger);
  }

  .log .debug {
    color: var(--faint);
  }

  .empty {
    display: grid;
    place-items: center;
    height: 90%;
    font-family: var(--font);
    color: var(--muted);
  }

  .down {
    position: absolute;
    right: 32px;
    bottom: 28px;
  }
</style>

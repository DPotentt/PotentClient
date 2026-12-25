<script lang="ts">
  // Mods, resource packs and shader packs from Modrinth, for one instance.
  import { untrack } from 'svelte';
  import { SvelteMap } from 'svelte/reactivity';
  import { api, errorMessage } from '../lib/api';
  import { InstanceContent, KINDS } from '../lib/content.svelte';
  import { count, formatDate } from '../lib/format';
  import Icon from '../lib/Icon.svelte';
  import ModIcon from '../lib/ModIcon.svelte';
  import { instancesState, nav } from '../lib/state.svelte';
  import type { ContentKind, ModrinthHit, ModrinthSort } from '../lib/types';

  const CATEGORIES: Record<ContentKind, string[]> = {
    mod: ['optimization', 'utility', 'adventure', 'decoration', 'equipment', 'food', 'game-mechanics', 'library', 'magic', 'management', 'minigame', 'mobs', 'social', 'storage', 'technology', 'transportation', 'worldgen', 'cursed'],
    resource_pack: ['simplistic', 'realistic', 'themed', 'vanilla-like', 'decoration', 'combat', 'tweaks', 'utility', 'modded', 'cursed'],
    shader: ['realistic', 'semi-realistic', 'vanilla-like', 'fantasy', 'cartoon', 'atmosphere', 'potato', 'low', 'medium', 'high', 'cursed'],
  };
  const SORTS: { id: ModrinthSort; label: string }[] = [
    { id: 'relevance', label: 'Best match' },
    { id: 'downloads', label: 'Most downloads' },
    { id: 'follows', label: 'Most followed' },
    { id: 'updated', label: 'Updated last' },
    { id: 'newest', label: 'Newest' },
  ];

  /** Tags that say nothing here: every hit works with Fabric, or needs no loader at all. */
  const LOADERS = ['fabric', 'quilt', 'forge', 'neoforge', 'babric', 'bta-babric', 'ornithe', 'legacy-fabric', 'rift', 'liteloader', 'modloader', 'minecraft', 'iris', 'optifine', 'canvas', 'vanilla'];

  let sort = $state<ModrinthSort>('relevance');
  let hits = $state.raw<ModrinthHit[] | null>(null);
  let total = $state(0);
  let loading = $state(false);
  let error = $state<string | null>(null);
  let message = $state.raw<{ bad: boolean; text: string } | null>(null);
  const working = new SvelteMap<string, true>();
  let request = 0;
  let list = $state<HTMLElement>();

  const kind = $derived(KINDS.find((k) => k.id === nav.kind)!);
  const target = $derived(instancesState.find(nav.target) ?? instancesState.find(nav.instance) ?? instancesState.byPlayTime[0] ?? null);
  const noMods = $derived(nav.kind === 'mod' && target?.loader === 'vanilla');
  const content = new InstanceContent();
  const present = $derived(new Set(content.items?.filter((item) => item.kind === nav.kind).map((item) => item.source?.project_id)));

  const readable = (name: string) => name.charAt(0).toUpperCase() + name.slice(1).replaceAll('-', ' ');

  $effect(() => {
    // Also when coming back to this page: something may have been removed in the meantime.
    if (nav.page === 'browse') void content.open(target?.id ?? null);
  });

  async function search(more: boolean) {
    if (!target) return;
    const mine = ++request;
    loading = true;
    error = null;
    try {
      const found = await api.searchModrinth({
        kind: nav.kind,
        text: nav.text,
        version: target.version,
        category: nav.category || null,
        sort,
        offset: more ? (hits?.length ?? 0) : 0,
      });
      if (mine !== request) return;
      const known = new Set(more ? hits?.map((hit) => hit.project_id) : []);
      hits = [...(more ? (hits ?? []) : []), ...found.hits.filter((hit) => !known.has(hit.project_id))];
      total = found.total_hits;
      if (!more) list?.scrollTo({ top: 0 });
    } catch (e) {
      if (mine === request) error = errorMessage(e);
    } finally {
      if (mine === request) loading = false;
    }
  }

  let searched = '';
  // Search when something changes, but only once the page has been opened, and not at every letter.
  $effect(() => {
    if (nav.page !== 'browse' || !target) return;
    const wanted = JSON.stringify([nav.kind, nav.text.trim(), target.version, nav.category, sort]);
    if (wanted === searched) return;
    const typing = searched !== '' && JSON.parse(searched)[1] !== nav.text.trim();
    const timer = setTimeout(() => {
      searched = wanted;
      untrack(() => void search(false));
    }, typing ? 300 : 0);
    return () => clearTimeout(timer);
  });

  function show(next: ContentKind) {
    if (nav.kind === next) return;
    nav.kind = next;
    nav.category = '';
    hits = null;
    searched = '';
  }

  async function install(hit: ModrinthHit) {
    if (!target) return;
    const [instance, wanted] = [target, nav.kind];
    working.set(hit.project_id, true);
    message = null;
    try {
      const done = await api.installFromModrinth(instance.id, wanted, hit.project_id);
      const extra = done.with.length > 0 ? `, with ${done.with.join(', ')}, which it needs` : '';
      message = { bad: false, text: `${done.title} ${done.version} is in ${instance.name}${extra}.` };
      void content.open(target?.id ?? null);
    } catch (e) {
      message = { bad: true, text: errorMessage(e) };
    } finally {
      working.delete(hit.project_id);
    }
  }

  function openPage(path: string) {
    api.openLink(`https://modrinth.com/${path}`).catch((e) => (message = { bad: true, text: errorMessage(e) }));
  }
</script>

<div class="page" bind:this={list}>
  <div class="page-inner">
    <header>
      <div>
        <h1 class="page-title">Browse</h1>
        <p class="muted">From <button class="link" onclick={() => openPage('')}>Modrinth</button>. Downloads are checked and go straight into your instance.</p>
      </div>
      <label class="target">
        <span class="muted">Add to</span>
        <select value={target?.id} onchange={(e) => (nav.target = e.currentTarget.value)} disabled={!target}>
          {#each instancesState.byPlayTime as instance (instance.id)}
            <option value={instance.id}>{instance.name}{instance.name.includes(instance.version) ? '' : ` (${instance.version})`}</option>
          {/each}
        </select>
      </label>
    </header>

    <div class="tools">
      <div class="segmented">
        {#each KINDS as k (k.id)}
          <button class={{ active: nav.kind === k.id }} aria-pressed={nav.kind === k.id} onclick={() => show(k.id)}>{k.label}</button>
        {/each}
      </div>
      <label class="search">
        <Icon name="search" size={17} />
        <input type="text" placeholder="Search {kind.label.toLowerCase()}" bind:value={nav.text} aria-label="Search {kind.label.toLowerCase()}" />
      </label>
      <select bind:value={nav.category} aria-label="Category">
        <option value="">All categories</option>
        {#each CATEGORIES[nav.kind] as name (name)}<option value={name}>{readable(name)}</option>{/each}
      </select>
      <select bind:value={sort} aria-label="Order">
        {#each SORTS as s (s.id)}<option value={s.id}>{s.label}</option>{/each}
      </select>
    </div>

    {#if instancesState.list?.length === 0}
      <p class="note warn">Make an instance first, so that there is a place for what you add.
        <button onclick={() => nav.show('instances')}>To the instances</button></p>
    {/if}
    {#if noMods}
      <p class="note warn">{target?.name} is played without mods (Vanilla). Pick another instance, or change that with "Edit" in its options.</p>
    {:else if nav.kind === 'shader'}
      <p class="note">Shader packs need a shader mod such as Iris in the same instance. That has not been tested together with Potent Client yet.</p>
    {/if}
    {#if nav.kind === 'mod' && !noMods && target}
      <p class="muted fine">These work with Fabric and Minecraft {target.version}, say their authors. Most haven't been tested with Potent Client: if the game doesn't start, switch the newest one off.</p>
    {/if}
    {#if message}
      <p class={['note result', { bad: message.bad, good: !message.bad }]} role={message.bad ? 'alert' : 'status'}>
        <Icon name={message.bad ? 'alert' : 'check'} size={16} />
        <span>{message.text}</span>
        <button class="ghost" onclick={() => (message = null)} aria-label="Dismiss"><Icon name="close" size={14} /></button>
      </p>
    {/if}

    {#if error}
      <p class="note bad result"><span>{error}</span> <button onclick={() => search(false)}>Try again</button></p>
    {:else if hits?.length === 0}
      <p class="empty muted">Nothing fits "{nav.text}"{nav.category ? ` in ${readable(nav.category)}` : ''} for Minecraft {target?.version}.</p>
    {/if}

    <ul class={{ waiting: loading && hits !== null }}>
      {#if hits === null && !error && target}
        {#each { length: 6 } as _, i (i)}<li class="ghosted" aria-hidden="true"></li>{/each}
      {/if}
      {#each hits ?? [] as hit (hit.project_id)}
        {const there = $derived(present.has(hit.project_id))}
        <li>
          <div class="banner"><ModIcon url={hit.icon_url} kind={nav.kind} size={60} /></div>
          <div class="about">
            <div class="name">
              <button class="link title" onclick={() => openPage(`project/${hit.project_id}`)} title="Open its page on Modrinth">{hit.title}</button>
              <span class="faint">by {hit.author}</span>
            </div>
            <p class="muted">{hit.description}</p>
            <div class="facts">
              <span class="with-icon"><Icon name="download" size={14} /> {count(hit.downloads)}</span>
              <span class="with-icon"><Icon name="heart" size={14} /> {count(hit.follows)}</span>
              {#if hit.date_modified}<span class="with-icon"><Icon name="clock" size={14} /> {formatDate(hit.date_modified)}</span>{/if}
              {#each hit.display_categories.filter((name) => !LOADERS.includes(name)).slice(0, 3) as name (name)}<span class="badge">{readable(name)}</span>{/each}
            </div>
          </div>
          <button
            class={['add with-icon', { there }]}
            disabled={there || noMods || !target || working.has(hit.project_id)}
            onclick={() => install(hit)}
          >
            <Icon name={there ? 'check' : 'download'} size={16} />
            {working.has(hit.project_id) ? 'Adding…' : there ? 'Added' : 'Add'}
          </button>
        </li>
      {/each}
    </ul>
    {#if hits && hits.length > 0 && hits.length < total}
      <button class="more" disabled={loading} onclick={() => search(true)}>{loading ? 'Loading…' : `Show more (${count(total - hits.length)} left)`}</button>
    {/if}
  </div>
</div>

<style>
  header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 16px;
  }

  .link {
    padding: 0;
    border: none;
    background: none !important;
    color: var(--accent-bright);
    font-weight: 700;
  }

  .link:hover {
    text-decoration: underline;
  }

  .target {
    display: flex;
    align-items: center;
    gap: 10px;
    min-width: 0;
  }

  .target select {
    max-width: 270px;
    font-weight: 700;
  }

  select,
  .search input {
    height: 40px;
    border-radius: 8px;
    background: var(--bg);
  }

  .tools {
    display: flex;
    flex-wrap: wrap;
    gap: 10px;
  }

  .tools .segmented {
    height: 40px;
    border-radius: 8px;
    padding: 3px;
    background: var(--bg);
  }

  .tools .segmented button {
    border-radius: 7px;
    font-weight: 700;
  }

  .search {
    position: relative;
    flex: 1 1 200px;
  }

  .search :global(svg) {
    position: absolute;
    left: 13px;
    top: 11px;
    color: var(--muted);
    pointer-events: none;
  }

  .search input {
    width: 100%;
    padding-left: 39px;
  }

  .result {
    display: flex;
    align-items: center;
    gap: 10px;
  }

  .result span {
    flex: 1;
  }

  .result.good {
    color: var(--text);
    background: #3b1f6b;
  }

  ul {
    display: grid;
    grid-template-columns: repeat(auto-fill, minmax(290px, 1fr));
    gap: 14px;
    margin: 0;
    padding: 0;
    list-style: none;
    transition: opacity 0.15s;
  }

  ul.waiting {
    opacity: 0.55;
  }

  li {
    display: flex;
    flex-direction: column;
    overflow: hidden;
    border-radius: 12px;
    background: var(--surface);
    border: 1px solid var(--border);
    transition: border-color 0.2s;
  }

  li:hover {
    border-color: rgba(168, 85, 247, 0.5);
  }

  .ghosted {
    height: 262px;
    opacity: 0.6;
  }

  .banner {
    display: grid;
    place-items: center;
    height: 92px;
    flex-shrink: 0;
    background: var(--surface-2);
  }

  .about {
    flex: 1;
    display: flex;
    flex-direction: column;
    min-width: 0;
    padding: 12px 16px 14px;
  }

  .name {
    display: flex;
    flex-wrap: wrap;
    align-items: baseline;
    gap: 0 9px;
  }

  .title {
    font-size: 16px;
    font-weight: 700;
    color: var(--text);
    text-align: left;
  }

  .name .faint,
  .facts {
    font-size: 12.5px;
  }

  .about p {
    display: -webkit-box;
    -webkit-line-clamp: 2;
    line-clamp: 2;
    -webkit-box-orient: vertical;
    overflow: hidden;
    margin: 3px 0 10px;
    font-size: 13px;
  }

  .facts {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 4px 14px;
    margin-top: auto;
    color: var(--muted);
  }

  .facts .with-icon {
    gap: 5px;
  }

  .facts .badge + .badge {
    margin-left: -7px;
  }

  .add {
    height: 40px;
    flex-shrink: 0;
    justify-content: center;
    border: none;
    border-radius: 0;
    color: #fff;
    background: var(--fill);
    font-weight: 700;
  }

  .add:hover:not(:disabled) {
    background: var(--fill-hover);
  }

  /* The outline would be cut off at the edge of the card. */
  .add:focus-visible {
    outline-offset: -4px;
  }

  .add.there {
    background: var(--surface-3);
  }

  .more {
    align-self: center;
    padding: 9px 22px;
  }

  .fine {
    margin: -8px 2px -4px;
    font-size: 12.5px;
  }

  .empty {
    padding: 50px 0;
    text-align: center;
  }
</style>

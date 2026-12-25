<script lang="ts">
  import { onMount } from 'svelte';
  import { api, errorMessage } from '../lib/api';
  import { formatDate, roughTime, timeAgo } from '../lib/format';
  import island from '../assets/island.svg';
  import Icon from '../lib/Icon.svelte';
  import InstanceChips from '../lib/InstanceChips.svelte';
  import InstanceIcon from '../lib/InstanceIcon.svelte';
  import LaunchPanel from '../lib/LaunchPanel.svelte';
  import Logo from '../lib/Logo.svelte';
  import { Loadable } from '../lib/loadable.svelte';
  import OriginBadge from '../lib/OriginBadge.svelte';
  import Panel from '../lib/Panel.svelte';
  import PlayButton from '../lib/PlayButton.svelte';
  import PlayerFigure from '../lib/PlayerFigure.svelte';
  import { accountsState, instancesState, nav, settingsState } from '../lib/state.svelte';

  const NEWS_ON_HOME = 3;
  const news = new Loadable((refresh) => api.news(refresh));
  const notes = new Loadable((refresh) => api.patchNotes(refresh));
  let showAllNews = $state(false);
  let problem = $state<string | null>(null);

  const player = $derived(accountsState.active);
  const skin = $derived(player ? (accountsState.skins[player.id] ?? null) : null);
  const favourite = $derived(instancesState.byPlayTime[0] ?? null);
  // The others in the order they were played.
  const others = $derived(
    instancesState.byPlayTime
      .slice(1)
      .sort((a, b) => (b.last_played ?? 0) - (a.last_played ?? 0))
      .slice(0, 3),
  );
  const notice = $derived(settingsState.view?.notice);

  onMount(() => {
    news.load();
    notes.load();
  });

  function openLink(url: string) {
    problem = null;
    api.openLink(url).catch((e) => (problem = errorMessage(e)));
  }
</script>

<div class="page">
  <div class="page-inner">
    <section class="hero">
      <img class="island" src={island} alt="" />
      {#if player}
        <div class="figure"><PlayerFigure address={skin} slim={player.skin?.slim ?? false} name={player.name} /></div>
      {:else}
        <div class="figure"><Logo size={210} /></div>
      {/if}

      <div class="content">
        {#if favourite}
          <span class="eyebrow">{favourite.seconds_played > 0 ? 'Most played' : favourite.last_played ? 'Played last' : 'Ready when you are'}</span>
          <h1 class={{ long: favourite.name.length > 18 }}>{favourite.name}</h1>
          <div class="facts">
            <InstanceChips instance={favourite} />
            {#if favourite.seconds_played > 0}
              <span class="muted with-icon"><Icon name="clock" size={15} /> {roughTime(favourite.seconds_played)} played</span>
            {/if}
          </div>
          {#if notice}<p class="note">{notice}</p>{/if}
          <LaunchPanel instance={favourite}>
            <button class="round" onclick={() => nav.details(favourite.id)} title="Mods and options" aria-label="Mods and options of {favourite.name}">
              <Icon name="sliders" size={20} />
            </button>
          </LaunchPanel>
        {:else if instancesState.error}
          <h1 class="long">Something went wrong</h1>
          <p class="note bad">{instancesState.error}</p>
          <button onclick={() => instancesState.load()}>Try again</button>
        {:else if instancesState.list}
          <span class="eyebrow">Welcome</span>
          <h1 class="long">Make your <b>first instance</b></h1>
          <p class="muted">An instance is a Minecraft of its own: a version with its own worlds, mods and memory.</p>
          <button class="primary big with-icon" onclick={() => nav.show('instances')}><Icon name="plus" /> New instance</button>
        {/if}
      </div>
    </section>

    {#if others.length > 0}
      <section class="others" aria-label="Other instances">
        {#each others as instance (instance.id)}
          <div class="other">
            <button class="open" onclick={() => nav.details(instance.id)}>
              <InstanceIcon id={instance.id} size={40} />
              <span>
                <strong>{instance.name}</strong>
                <span class="muted">{instance.version} · {instance.last_played ? timeAgo(instance.last_played) : 'not played yet'}</span>
              </span>
            </button>
            <PlayButton {instance} compact />
          </div>
        {/each}
      </section>
    {/if}

    {#if problem}<p class="note bad">{problem}</p>{/if}

    <div class="columns">
      <Panel title="Minecraft news" status={news.status} error={news.error} onretry={() => news.load(true)}>
        {#snippet actions()}
          {#if news.data}
            <OriginBadge origin={news.data.origin} fetchedAt={news.data.fetched_at} loading={news.loading} onrefresh={() => news.load(true)} />
          {/if}
        {/snippet}
        {#if news.data?.data.length === 0}<p class="muted">No Java Edition news right now.</p>{/if}
        <div class="news">
          {#each (news.data?.data ?? []).slice(0, showAllNews ? undefined : NEWS_ON_HOME) as item (item.id)}
            <article>
              {#if item.image_url}<img src={item.image_url} alt="" loading="lazy" />{/if}
              <div>
                <span class="faint small">{formatDate(item.date)}</span>
                <h3>{item.title}</h3>
                <p class="muted clamp">{item.text}</p>
                {#if item.link}<button class="link" onclick={() => openLink(item.link!)}>Read more</button>{/if}
              </div>
            </article>
          {/each}
        </div>
        {#if (news.data?.data.length ?? 0) > NEWS_ON_HOME}
          <button class="link more" onclick={() => (showAllNews = !showAllNews)}>
            {showAllNews ? 'Show less' : `Show all ${news.data?.data.length}`}
          </button>
        {/if}
      </Panel>

      <Panel title="What's new in Minecraft" status={notes.status} error={notes.error} onretry={() => notes.load(true)}>
        <ul>
          {#each (notes.data?.data ?? []).slice(0, 5) as note (note.id)}
            <li>
              <div class="note-head">
                <strong>{note.version}</strong>
                <span class={['badge', { ok: note.kind === 'release' }]}>{note.kind === 'release' ? 'Release' : 'Snapshot'}</span>
                <span class="faint small">{formatDate(note.date)}</span>
              </div>
              <p class="muted clamp">{note.summary}</p>
              {#if note.link}<button class="link" onclick={() => openLink(note.link!)}>What changed</button>{/if}
            </li>
          {/each}
        </ul>
      </Panel>
    </div>
  </div>
</div>

<style>
  .hero {
    position: relative;
    display: flex;
    align-items: center;
    --shore: 26px;
    min-height: 480px;
    padding: 0 8px 60px;
  }

  .content {
    position: relative;
    z-index: 1;
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    gap: 14px;
    width: min(620px, 100%);
    pointer-events: none;
  }

  /* The empty parts of the box above let the mouse through to the figure, which can be turned. */
  .content :global(:is(button, .note, .message, .job)) {
    pointer-events: auto;
  }

  .content :global(.message) {
    width: 100%;
  }

  .eyebrow {
    font-size: 17px;
    font-weight: 300;
  }

  h1 {
    margin-top: -4px;
    font-size: 62px;
    font-weight: 700;
    letter-spacing: -0.035em;
    line-height: 1;
    overflow-wrap: anywhere;
  }

  h1.long {
    font-size: 44px;
  }

  h1:has(b) {
    font-weight: 300;
  }

  .facts {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 8px 16px;
  }

  .round {
    display: grid;
    place-items: center;
    width: 58px;
    height: 58px;
    padding: 0;
    border-radius: 12px;
    border: 1px solid var(--border-strong);
    background: var(--surface);
  }

  .big {
    height: 50px;
    padding: 0 24px;
    border-radius: 10px;
    font-size: 16px;
  }

  /* Whoever stands there stands in the middle of the island: 270 px from its left, and 250 px from its lower edge. */
  .island,
  .figure {
    position: absolute;
    right: var(--shore);
  }

  /* What comes below lies in front of the tip of the island. */
  .hero ~ :global(*) {
    position: relative;
    z-index: 1;
  }

  .island {
    bottom: -118px;
    width: 540px;
    pointer-events: none;
  }

  .figure {
    display: flex;
    justify-content: center;
    width: 540px;
    bottom: 100px;
    pointer-events: none;
  }

  .figure > :global(.player) {
    pointer-events: auto;
  }

  .others {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: 12px;
  }

  .other {
    display: flex;
    align-items: center;
    padding-right: 12px;
    position: relative;
    border-radius: 12px;
    background: var(--surface);
    border: 1px solid var(--border);
    border-bottom: 4px solid var(--fill);
    transition: background 0.2s;
  }

  .other:hover {
    background: var(--surface-2);
  }

  .open {
    flex: 1;
    min-width: 0;
    display: flex;
    align-items: center;
    gap: 12px;
    padding: 12px 10px 12px 14px;
    border: none;
    border-radius: 10px;
    background: none !important;
    text-align: left;
  }

  .open > span {
    display: flex;
    flex-direction: column;
    min-width: 0;
  }

  .open strong,
  .open .muted {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .open .muted,
  .small {
    font-size: 12.5px;
  }

  .columns {
    display: grid;
    grid-template-columns: minmax(0, 1.7fr) minmax(0, 1fr);
    gap: 16px;
    align-items: start;
  }

  .news {
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: 18px 16px;
  }

  article {
    display: flex;
    flex-direction: column;
    gap: 9px;
  }

  article img {
    width: 100%;
    aspect-ratio: 772 / 400;
    object-fit: cover;
    border-radius: 8px;
    background: var(--surface-3);
  }

  h3 {
    margin: 1px 0 4px;
    font-size: 14.5px;
    font-weight: 700;
    line-height: 1.3;
  }

  .clamp {
    display: -webkit-box;
    -webkit-line-clamp: 2;
    line-clamp: 2;
    -webkit-box-orient: vertical;
    overflow: hidden;
    font-size: 13px;
  }

  .link {
    margin-top: 5px;
    padding: 0;
    border: none;
    background: none !important;
    font-size: 13px;
    font-weight: 700;
    color: var(--accent-bright);
  }

  .link:hover {
    text-decoration: underline;
  }

  .more {
    margin-top: 14px;
  }

  ul {
    margin: 0;
    padding: 0;
    list-style: none;
    display: flex;
    flex-direction: column;
    gap: 14px;
  }

  .note-head {
    display: flex;
    align-items: center;
    gap: 8px;
    margin-bottom: 3px;
  }

  @media (max-width: 1080px) {
    .columns {
      grid-template-columns: 1fr;
    }
    .hero {
      --shore: -76px;
    }
    h1 {
      font-size: 58px;
    }
  }
</style>

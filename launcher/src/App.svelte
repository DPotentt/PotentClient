<script lang="ts">
  import { onMount } from 'svelte';
  import AccountsDialog from './lib/AccountsDialog.svelte';
  import { api } from './lib/api';
  import Background from './lib/Background.svelte';
  import ConfirmDialog from './lib/ConfirmDialog.svelte';
  import { friendsState } from './lib/friends.svelte';
  import { modulesState } from './lib/modules.svelte';
  import { GITHUB, plusState, YOUTUBE } from './lib/plus.svelte';
  import Icon, { type IconName } from './lib/Icon.svelte';
  import Logo from './lib/Logo.svelte';
  import { describe, fraction, percent } from './lib/progress';
  import ProgressBar from './lib/ProgressBar.svelte';
  import SkinFace from './lib/SkinFace.svelte';
  import { mark, startupMarks } from './lib/startup';
  import WindowButtons from './lib/WindowButtons.svelte';
  import { ownWindow } from './lib/window.svelte';
  import {
    accountsState,
    appState,
    catalogState,
    gameState,
    gpuState,
    instancesState,
    nav,
    type Page,
    settingsState,
  } from './lib/state.svelte';
  import UpdateDialog from './lib/UpdateDialog.svelte';
  import { updateState } from './lib/updates.svelte';
  import { shortModVersion } from './lib/variant';
  import Browse from './pages/Browse.svelte';
  import Create from './pages/Create.svelte';
  import Friends from './pages/Friends.svelte';
  import Home from './pages/Home.svelte';
  import Instances from './pages/Instances.svelte';
  import Plus from './pages/Plus.svelte';
  import SettingsPage from './pages/Settings.svelte';

  const pages: { id: Page; label: string; icon: IconName }[] = [
    { id: 'home', label: 'Home', icon: 'home' },
    { id: 'instances', label: 'Instances', icon: 'cube' },
    { id: 'browse', label: 'Browse', icon: 'compass' },
    { id: 'friends', label: 'Friends', icon: 'users' },
    { id: 'create', label: 'Create', icon: 'wand' },
    { id: 'plus', label: 'Potent+', icon: 'flask' },
    { id: 'settings', label: 'Settings', icon: 'sliders' },
  ];
  // Decorative motion runs only while the launcher is the active window and no game is running:
  // otherwise it would take CPU time from the game for nothing.
  let active = $state(document.hasFocus() && !document.hidden);
  const updateActive = () => (active = document.hasFocus() && !document.hidden);
  // The background fades in after the first frame, so that it doesn't hold up the start.
  let decorated = $state(false);
  const app = appState;
  const look = $derived(settingsState.view?.settings.launcher);
  const activity = $derived(gameState.status.activity);
  const account = $derived(accountsState.active);

  onMount(() => {
    const settings = settingsState.load();
    instancesState.load();
    accountsState.start();
    gameState.start();
    friendsState.start();
    plusState.start();
    modulesState.start();
    catalogState.load();
    gpuState.load();
    void Promise.all([app.load(), settings]).then(() => {
      if (app.data?.updates && settingsState.view?.settings.launcher.look_for_updates) updateState.start();
    });
    // Two frames later the first frame has been painted; the launcher logs its startup time.
    requestAnimationFrame(() =>
      requestAnimationFrame(() => {
        mark('first frame');
        void api.uiReady(startupMarks()).catch(() => {});
        decorated = true;
      }),
    );
  });

  function open(page: Page) {
    // Pressed again, the tab goes back to all instances.
    if (page === 'instances' && nav.page === page) nav.instance = null;
    nav.show(page);
  }

  /** What went wrong stands where the accounts are. */
  async function linkDiscord() {
    await plusState.connectDiscord();
    if (plusState.error) accountsState.dialogOpen = true;
  }

  /** To where the job can be followed. */
  function showJob() {
    const id = gameState.status.instance;
    if (id && instancesState.byPlayTime[0]?.id !== id) nav.details(id);
    else nav.show(id ? 'home' : 'instances');
  }
</script>

<svelte:window onfocus={updateActive} onblur={updateActive} />
<svelte:document onvisibilitychange={updateActive} />

<div class={['app', { still: !active || gameState.running, framed: !ownWindow.maximized }]}>
  {#if decorated && look}
    <div class="behind"><Background kind={look.background} motion={look.motion} /></div>
  {/if}

  <header class="top" data-tauri-drag-region>
    <button class="brand" onclick={() => nav.show('home')} title="Home" tabindex="-1">
      <Logo size={32} />
      <span class="wordmark">Potent <b>Client</b></span>
    </button>

    <nav aria-label="Main">
      {#each pages as p (p.id)}
        <button class={{ active: nav.page === p.id }} aria-current={nav.page === p.id ? 'page' : undefined} onclick={() => open(p.id)}>
          <Icon name={p.icon} size={17} />
          <span>{p.label}</span>
          {#if p.id === 'friends' && friendsState.news > 0}
            <span class="news" title="New messages and requests">{friendsState.news > 99 ? '99+' : friendsState.news}</span>
          {/if}
        </button>
      {/each}
    </nav>

    <div class="right" data-tauri-drag-region>
      <button class="account" onclick={() => (accountsState.dialogOpen = true)} aria-haspopup="dialog">
        {#if account}
          <SkinFace {account} size={30} />
        {:else}
          <span class="avatar"><Icon name="user" size={16} /></span>
        {/if}
        <span class="who">
          <strong>{account?.name ?? 'Sign in'}</strong>
          {#if accountsState.signingIn}
            <span>Signing in…</span>
          {:else if account?.needs_sign_in}
            <span class="attention">Sign in again</span>
          {/if}
        </span>
        <Icon name="chevron" size={14} />
      </button>
      <WindowButtons />
    </div>
  </header>

  <main class={{ switched: nav.switched }}>
    {#if settingsState.error}
      <p class="note bad global-error">Settings could not be loaded: {settingsState.error}</p>
    {/if}
    <!-- Pages stay mounted so that what they have loaded survives switching pages. -->
    <div class="view" hidden={nav.page !== 'home'}><Home /></div>
    <div class="view" hidden={nav.page !== 'instances'}><Instances /></div>
    <div class="view" hidden={nav.page !== 'browse'}><Browse /></div>
    <div class="view" hidden={nav.page !== 'friends'}><Friends /></div>
    <div class="view" hidden={nav.page !== 'create'}><Create /></div>
    <div class="view" hidden={nav.page !== 'plus'}><Plus /></div>
    <div class="view" hidden={nav.page !== 'settings'}><SettingsPage /></div>
  </main>

  <footer class="bottom">
    <div class="left">
      <button class="console" onclick={() => gameState.run(api.openConsole())} title="Show the game's log">
        <Icon name="terminal" size={16} /> Console
        {#if gameState.running}<span class="live" title="Minecraft is running"></span>{/if}
      </button>
      <button class="sign" onclick={() => gameState.run(api.openLink(plusState.invite))} title="Our Discord server" aria-label="Our Discord server">
        <Icon name="discord" size={19} />
      </button>
      <button class="sign" onclick={() => gameState.run(api.openLink(YOUTUBE))} title="Our YouTube channel" aria-label="Our YouTube channel">
        <Icon name="youtube" size={19} />
      </button>
      <button class="console" onclick={() => gameState.run(api.openLink(GITHUB))} title="Everything of ours that runs on your computer can be read on GitHub">
        <Icon name="github" size={17} /> Open source
      </button>
      {#if plusState.canLink}
        <button class="console" onclick={linkDiscord} disabled={plusState.busy} title="Connect your Discord account with your Minecraft account">
          <Icon name="discord" size={16} /> {plusState.linking ? 'Waiting for Discord…' : 'Link Discord'}
        </button>
      {/if}
    </div>
    {#if gameState.busy}
      <button class="job" onclick={showJob} title="Show">
        <span class="job-line">
          <span class="job-text">{describe(activity)}</span>
          <span>{percent(activity) ?? ''}</span>
        </span>
        {#if !gameState.running}<ProgressBar value={fraction(activity)} label={describe(activity)} thin />{/if}
      </button>
    {/if}
    {#if updateState.found}
      <button class="update" onclick={() => (updateState.dialogOpen = true)} aria-haspopup="dialog">
        <Icon name="download" size={16} /> {updateState.phase === 'ready' ? 'Restart to finish the update' : `Update to ${updateState.found.version}`}
      </button>
    {/if}
    <p class="build">
      {#if app.data}
        {#if app.data.demo}
          <span class="attention" title="Can start Minecraft's free demo without an account. For testing, not for release.">Developer build</span>
        {/if}
        <span>Launcher {app.data.launcher_version}</span>
        {#if app.data.client_mod}
          <span title="For Minecraft {app.data.client_mod.minecraft.join(', ')}">Client {shortModVersion(app.data.client_mod.version)}</span>
        {:else}
          <span class="attention">Without the Potent Client mod</span>
        {/if}
      {/if}
    </p>
  </footer>
</div>
<AccountsDialog />
<ConfirmDialog />
<UpdateDialog />

<style>
  /* Moving decoration carries the class `ambient`. */
  .app.still :global(.ambient) {
    animation-play-state: paused;
  }

  .app {
    position: relative;
    height: 100%;
    display: flex;
    flex-direction: column;
    background: var(--bg);
  }

  /* The window has no frame of the system's, and mustn't run into what is behind it. */
  .app.framed::after {
    content: '';
    position: absolute;
    inset: 0;
    z-index: 5;
    border: 1px solid var(--border-strong);
    pointer-events: none;
  }

  .app > :not(.behind) {
    position: relative;
  }

  .behind {
    position: absolute;
    inset: 0;
    animation: appear 0.7s ease-out;
  }

  @keyframes appear {
    from {
      opacity: 0;
    }
  }

  .top {
    display: grid;
    grid-template-columns: 1fr auto 1fr;
    align-items: center;
    gap: 16px;
    height: 66px;
    flex-shrink: 0;
    padding: 0 14px 0 18px;
  }

  .brand {
    justify-self: start;
    display: flex;
    align-items: center;
    gap: 10px;
    padding: 4px 8px 4px 2px;
    border: none;
    background: none !important;
  }

  .wordmark {
    font-size: 19px;
    font-weight: 300;
    letter-spacing: -0.02em;
    white-space: nowrap;
  }

  nav {
    display: flex;
    align-self: stretch;
    gap: 2px;
  }

  nav button {
    display: flex;
    align-items: center;
    gap: 8px;
    position: relative;
    padding: 0 15px;
    border: none;
    background: none !important;
    color: var(--muted);
  }

  /* The line under the page that is open. */
  nav button::after {
    content: '';
    position: absolute;
    left: 15px;
    right: 15px;
    bottom: 12px;
    height: 3px;
    border-radius: 3px;
    background: var(--fill-hover);
    transform: scaleX(0);
    transition: transform 0.2s var(--ease);
  }

  nav button.active::after {
    transform: none;
  }

  @media (max-width: 1320px) {
    .top {
      gap: 12px;
    }

    nav button {
      gap: 6px;
      padding: 0 10px;
    }
  }

  /* Words say more than pictures where there is no room for both. */
  @media (max-width: 1260px) {
    nav button {
      padding: 0 11px;
    }

    nav button > :global(svg) {
      display: none;
    }
  }

  nav button:hover,
  nav button.active {
    color: #fff;
  }

  .news {
    min-width: 19px;
    padding: 0 5px;
    border-radius: 7px;
    background: #fff;
    color: #6d28d9;
    font-size: 11.5px;
    font-weight: 700;
    line-height: 19px;
    text-align: center;
  }

  .right {
    justify-self: end;
    display: flex;
    align-items: center;
    gap: 9px;
    min-width: 0;
  }

  .job {
    display: flex;
    flex-direction: column;
    justify-content: center;
    gap: 4px;
    flex: 0 1 340px;
    min-width: 0;
    height: 34px;
    padding: 0 12px;
    border-radius: 7px;
    font-size: 12px;
    text-align: left;
    background: var(--surface-2);
    border-color: rgba(168, 85, 247, 0.4);
  }

  .job-line {
    display: flex;
    justify-content: space-between;
    gap: 8px;
    font-variant-numeric: tabular-nums;
  }

  .job-text {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .update {
    display: inline-flex;
    align-items: center;
    gap: 7px;
    padding: 6px 13px;
    border-radius: 7px;
    font-size: 13px;
    font-weight: 700;
    color: #fff;
    border-color: transparent;
    background: var(--fill);
  }

  .update:hover:not(:disabled) {
    background: var(--fill-hover);
  }

  .account {
    display: flex;
    align-items: center;
    gap: 9px;
    min-width: 0;
    height: 44px;
    padding: 0 12px 0 7px;
    border-radius: 10px;
    text-align: left;
    background: var(--surface);
    border: 1px solid var(--border);
  }

  .account > :global(svg) {
    flex-shrink: 0;
    color: var(--muted);
  }

  .avatar {
    width: 30px;
    height: 30px;
    flex-shrink: 0;
    border-radius: 7px;
    display: grid;
    place-items: center;
    background: var(--surface-3);
    color: var(--muted);
  }

  .who {
    display: flex;
    flex-direction: column;
    min-width: 0;
    line-height: 1.25;
  }

  .who strong {
    font-size: 13.5px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .who span {
    font-size: 11px;
    white-space: nowrap;
    color: var(--muted);
  }

  .attention,
  .who .attention {
    color: var(--warn);
  }

  main {
    flex: 1;
    min-height: 0;
    display: flex;
    flex-direction: column;
  }

  .global-error {
    margin: 0 32px 12px;
  }

  .view {
    flex: 1;
    min-height: 0;
  }

  .switched .view {
    animation: page-in 0.3s var(--ease);
  }

  .view[hidden] {
    display: none;
  }

  @keyframes page-in {
    from {
      opacity: 0;
      transform: translateY(8px);
    }
  }

  .bottom {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 16px;
    height: 46px;
    flex-shrink: 0;
    padding: 0 16px;
    background: var(--surface);
    border-top: 1px solid var(--border);
  }

  .console {
    display: inline-flex;
    align-items: center;
    gap: 8px;
    height: 32px;
    border-radius: 8px;
    background: transparent;
    font-size: 13px;
    font-weight: 700;
  }

  .left {
    display: flex;
    align-items: center;
    gap: 8px;
  }

  .sign {
    display: grid;
    place-items: center;
    width: 36px;
    height: 32px;
    padding: 0;
    border-radius: 8px;
    background: transparent;
    color: var(--muted);
  }

  .sign:hover {
    color: var(--text);
  }

  .console :global(svg) {
    color: var(--accent-bright);
  }

  .live {
    width: 8px;
    height: 8px;
    border-radius: 50%;
    background: var(--accent-bright);
    box-shadow: 0 0 0 3px rgba(168, 85, 247, 0.28);
  }

  @media (max-width: 1090px) {
    .who {
      display: none;
    }

    nav button {
      padding-inline: 8px;
    }
  }

  .build {
    display: flex;
    flex-shrink: 0;
    gap: 14px;
    font-size: 12px;
    color: var(--muted);
  }
</style>

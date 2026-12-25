<script lang="ts">
  // The launcher's settings. A change is checked by the launcher's core and saved at once; what can't be saved is shown
  // where it is wrong.
  import { onMount, tick, untrack } from 'svelte';
  import { api, errorMessage } from '../lib/api';
  import Background, { BACKGROUNDS } from '../lib/Background.svelte';
  import { find } from '../lib/find.svelte';
  import { friendsState } from '../lib/friends.svelte';
  import { gib, primaryDevice, shortDeviceName } from '../lib/format';
  import Icon, { type IconName } from '../lib/Icon.svelte';
  import LicencesDialog from '../lib/LicencesDialog.svelte';
  import { Loadable } from '../lib/loadable.svelte';
  import Logo from '../lib/Logo.svelte';
  import MemoryPicker from '../lib/MemoryPicker.svelte';
  import PictureChooser from '../lib/PictureChooser.svelte';
  import { GITHUB, plusState } from '../lib/plus.svelte';
  import Row from '../lib/Row.svelte';
  import SettingsStorage from '../lib/SettingsStorage.svelte';
  import SettingsSystem from '../lib/SettingsSystem.svelte';
  import SkinFace from '../lib/SkinFace.svelte';
  import { accountsState, appState, confirmState, gameState, gpuState, nav, plain, settingsState } from '../lib/state.svelte';
  import SwitchRow from '../lib/SwitchRow.svelte';
  import { updateState } from '../lib/updates.svelte';
  import type { GraphicsBackend, Issue, LauncherSettings, Preset, Settings } from '../lib/types';

  const SECTIONS: { id: string; label: string; icon: IconName }[] = [
    { id: 'general', label: 'General', icon: 'sliders' },
    { id: 'appearance', label: 'Appearance', icon: 'palette' },
    { id: 'game', label: 'Game', icon: 'game' },
    { id: 'graphics', label: 'Graphics', icon: 'gpu' },
    { id: 'java', label: 'Java', icon: 'java' },
    { id: 'accounts', label: 'Accounts', icon: 'user' },
    { id: 'storage', label: 'Storage', icon: 'disk' },
    { id: 'network', label: 'Network', icon: 'globe' },
    { id: 'system', label: 'System', icon: 'chip' },
    { id: 'about', label: 'About', icon: 'info' },
  ];
  let chooser = $state<PictureChooser>();

  function ownBackground() {
    if (!plusState.may('launcher')) nav.show('plus');
    else if (plusState.pictures.launcher) draft!.launcher.background = 'own';
    else chooser?.choose('launcher');
  }

  const PRESETS: { id: Preset; label: string; text: string }[] = [
    { id: 'max_fps', label: 'Max FPS', text: 'No VSync and no limit. Lowest input lag; may tear.' },
    { id: 'balanced', label: 'Balanced', text: 'VSync on: no tearing, even frames.' },
    { id: 'battery_saver', label: 'Battery saver', text: 'VSync on and at most 60 FPS.' },
  ];
  const BACKENDS: { id: GraphicsBackend; label: string; text: string }[] = [
    { id: 'auto', label: 'Automatic', text: "Minecraft chooses. The newest versions try Vulkan first and use OpenGL if it doesn't start." },
    { id: 'vulkan', label: 'Vulkan', text: "Minecraft's own Vulkan renderer (26.2 and newer). Older versions use OpenGL." },
    { id: 'opengl', label: 'OpenGL', text: "Minecraft's classic renderer. Some mods only work with this one." },
    {
      id: 'potent_wgpu',
      label: 'Potent renderer',
      text: "Our own renderer, written in Rust. On the only computer that has tried it so far (Intel Iris Xe), it's the fastest with 26.4.1, but not with 1.21.11. It needs Potent Client; without it, if it doesn't start, or if another mod needs OpenGL (such as Flashback in 1.21.11), Minecraft uses its own.",
    },
  ];
  const STARTS: { id: LauncherSettings['on_game_start']; label: string }[] = [
    { id: 'keep', label: 'Stays open' },
    { id: 'minimize', label: 'Is minimized' },
    { id: 'hide', label: 'Hides until the game ends' },
  ];
  const SIZES: [number, number][] = [
    [1280, 720],
    [1600, 900],
    [1920, 1080],
    [2560, 1440],
  ];

  const javas = new Loadable(() => api.javaInstalls());
  let draft = $state<Settings | null>(null);
  /** What the launcher has saved, as text. */
  let saved = '';
  let issues = $state<Issue[]>([]);
  let message = $state.raw<{ bad: boolean; text: string } | null>(null);
  let javaPath = $state('');
  let javaCheck = $state<{ ok: boolean; text: string } | null>(null);
  let nothing = $state(false);
  let licencesOpen = $state(false);
  let pane = $state<HTMLElement>();
  let timer: ReturnType<typeof setTimeout> | undefined;

  const view = $derived(settingsState.view);
  const device = $derived(primaryDevice(gpuState.data));
  const total = $derived(view?.total_memory_mb ?? null);
  const maxMemory = $derived(total ? Math.max(1024, Math.min(65536, total - 1024)) : 65536);
  const searching = $derived(find.words.length > 0);
  const account = $derived(accountsState.active);
  const updateText = $derived.by(() => {
    if (updateState.found) return `Version ${updateState.found.version} is there.`;
    if (updateState.phase === 'checking') return 'Looking…';
    return updateState.newest ? 'This is the newest version.' : 'Every update has to be signed by the makers of Potent Client.';
  });

  onMount(() => {
    void javas.load();
  });

  // Take in what is saved when it loads or changes elsewhere, but don't lose what is being typed.
  $effect(() => {
    const incoming = view?.settings;
    if (!incoming) return;
    const text = JSON.stringify(incoming);
    untrack(() => {
      if (!draft || JSON.stringify(draft) === saved) {
        draft = plain(incoming);
        javaPath = incoming.java.path ?? '';
      }
      saved = text;
    });
  });

  /** What isn't a number can't even be sent. */
  function notNumbers(s: Settings): Issue[] {
    const numbers: [string, number][] = [
      ['memory.max_mb', s.memory.max_mb],
      ['display.width', s.display.width],
      ['display.height', s.display.height],
      ['graphics.fps_limit', s.graphics.fps_limit],
      ['launcher.kept_logs', s.launcher.kept_logs],
      ['launcher.parallel_downloads', s.launcher.parallel_downloads],
    ];
    return numbers.filter(([, n]) => !Number.isInteger(n) || n < 0).map(([field]) => ({ field, message: 'Enter a whole number.' }));
  }

  $effect(() => {
    if (!draft) return;
    const text = JSON.stringify(draft);
    if (text === saved) {
      issues = [];
      return;
    }
    const wrong = notNumbers(draft);
    if (wrong.length > 0) {
      issues = wrong;
      return;
    }
    const wait = setTimeout(() => void save(text), 250);
    return () => clearTimeout(wait);
  });

  async function save(text: string) {
    try {
      const wanted = JSON.parse(text) as Settings;
      const check = await api.checkSettings(wanted);
      if (JSON.stringify(draft) !== text) return;
      issues = check.issues;
      if (issues.length > 0) return;
      const before = view?.settings ? plain(view.settings) : wanted;
      const result = await settingsState.save(wanted);
      // The core gives a preset its name back. What was changed in the meantime is saved next.
      if (JSON.stringify(draft) === text) draft = plain(result.settings);
      say(savedText(before, result.settings));
    } catch (e) {
      say(errorMessage(e), true);
    }
  }

  function say(text: string, bad = false) {
    clearTimeout(timer);
    message = { bad, text };
    timer = setTimeout(() => (message = null), bad ? 9000 : Math.max(1800, text.length * 65));
  }

  /** The part that the Potent Client mod changes in the running game. */
  const live = (s: Settings) => JSON.stringify([s.graphics.fps_limit, s.graphics.vsync, s.display.fullscreen]);

  function savedText(before: Settings, after: Settings): string {
    const { activity } = gameState.status;
    const same = JSON.stringify({ ...before, launcher: 0 }) === JSON.stringify({ ...after, launcher: 0 });
    if (activity.state !== 'running' || same) return 'Saved';
    const has = activity.client_mod !== null && activity.client_mod.state !== 'other_version';
    return has && live(before) !== live(after) ? 'Saved, and changed in the running game' : 'Saved. The game uses it the next time it starts';
  }

  const wrongIn = (...fields: string[]) => issues.filter((i) => fields.includes(i.field)).map((i) => i.message);

  async function applyPreset(preset: Preset) {
    if (!draft) return;
    try {
      draft = await api.presetSettings(plain(draft), preset);
    } catch (e) {
      say(errorMessage(e), true);
    }
  }

  async function reset() {
    const question = { title: 'Reset all settings?', text: 'Everything here goes back to how it was at the beginning. Instances and accounts stay.', action: 'Reset' };
    if (!(await confirmState.ask(question))) return;
    try {
      const result = await settingsState.reset();
      draft = plain(result.settings);
      saved = JSON.stringify(result.settings);
      javaPath = '';
      javaCheck = null;
      say('All settings were reset');
    } catch (e) {
      say(errorMessage(e), true);
    }
  }

  async function deleteFriends() {
    const text = 'All of your friends and chats are gone after this, for your friends as well. It can\'t be undone.';
    if (!(await confirmState.ask({ title: 'Delete your friends data?', text, action: 'Delete everything' }, true))) return;
    try {
      settingsState.view = await api.deleteFriends();
      say('Deleted. Friends is turned off');
    } catch (e) {
      say(errorMessage(e), true);
    }
  }

  async function checkJava() {
    javaCheck = null;
    try {
      const install = await api.inspectJava(javaPath.trim());
      javaCheck = { ok: true, text: `Java ${install.version}${install.vendor ? ` (${install.vendor})` : ''}` };
      if (draft) draft.java.path = install.path;
    } catch (e) {
      javaCheck = { ok: false, text: errorMessage(e) };
    }
  }

  function goto(id: string) {
    find.text = '';
    nav.section = id;
    pane?.scrollTo({ top: 0 });
  }

  // Rows hide themselves, so only the page knows whether any is left.
  $effect(() => {
    void find.words;
    void tick().then(() => (nothing = searching && !pane?.querySelector('[data-row]')));
  });
</script>

{#snippet heading(id: string)}
  {const section = $derived(SECTIONS.find((s) => s.id === id)!)}
  <h2 class="with-icon"><Icon name={section.icon} size={20} /> {section.label}</h2>
{/snippet}

<div class="settings">
  <aside>
    <label class="search">
      <Icon name="search" size={16} />
      <input type="text" placeholder="Search settings" bind:value={find.text} aria-label="Search settings" />
    </label>
    <div class="sections" role="navigation" aria-label="Settings">
      {#each SECTIONS as s (s.id)}
        <button class={{ active: !searching && nav.section === s.id }} aria-current={!searching && nav.section === s.id ? 'true' : undefined} onclick={() => goto(s.id)}>
          <Icon name={s.icon} size={17} /> {s.label}
        </button>
      {/each}
    </div>
  </aside>

  <div class="pane" bind:this={pane}>
    {#if view?.notice}<p class="note warn">{view.notice}</p>{/if}
    {#if nothing}<p class="muted none">No setting fits "{find.text}".</p>{/if}
    {#if !draft}
      {#if settingsState.error}
        <p class="note bad">{settingsState.error} <button onclick={() => settingsState.load()}>Try again</button></p>
      {/if}
    {:else}
      {#if searching || nav.section === 'general'}
        <section>
          {@render heading('general')}
          <Row title="When the game starts, the launcher" words="window visibility minimize hide close">
            {#snippet control()}
              <select bind:value={draft!.launcher.on_game_start} aria-label="When the game starts, the launcher">
                {#each STARTS as s (s.id)}<option value={s.id}>{s.label}</option>{/each}
              </select>
            {/snippet}
          </Row>
          <SwitchRow title="Show the launcher when the game ends" text="It comes to the front. After a crash it always does." bind:checked={draft.launcher.front_after_game} />
          <SwitchRow title="Quit the launcher when the game ends" text="Not after a crash, so that you see what happened." words="close" bind:checked={draft.launcher.quit_after_game} />
          <SwitchRow title="Open the console with the game" text="A window with the game's log. The button at the bottom left opens it at any time." words="log" bind:checked={draft.launcher.open_console} />
          <SwitchRow title="Close the console with the game" text="It stays open after a crash." words="log" bind:checked={draft.launcher.close_console} />
          <SwitchRow title="Ask before removing something" text="For mods, versions and resetting the settings. Removing a whole instance always asks." words="confirm warn" bind:checked={draft.launcher.confirm_actions} />
          <SwitchRow title="Show snapshots" text="Test versions of Minecraft in the list for new instances. They can damage worlds." words="versions" bind:checked={draft.game.show_snapshots} />
          {#if appState.data?.updates}
            <SwitchRow title="Look for a newer launcher" text="When it starts. It never installs one without asking." words="update version" bind:checked={draft.launcher.look_for_updates} />
          {/if}
          {#if friendsState.view.state !== 'unavailable'}
            <SwitchRow title="Friends and chat" text="Potent Client's own server then knows your player name, your friends and your messages of the last 30 days." words="social messages privacy" bind:checked={draft.launcher.friends} />
            {#if friendsState.view.state === 'online'}
              <Row title="Delete my friends data" text="Your friends, chats and name are deleted from the server, and friends is turned off." words="social privacy account remove">
                {#snippet control()}<button class="danger" onclick={deleteFriends}>Delete</button>{/snippet}
              </Row>
            {/if}
          {/if}
          {#if appState.data?.discord}
            <SwitchRow title="Show on Discord" text="While you play, your Discord profile says Potent Client, the Minecraft version and for how long. Never which server." words="rich presence status activity profile privacy" bind:checked={draft.launcher.discord} />
          {/if}
          <Row title="Reset all settings" text="Instances and accounts stay." words="default">
            {#snippet control()}<button class="danger" onclick={reset}>Reset</button>{/snippet}
          </Row>
        </section>
      {/if}

      {#if searching || nav.section === 'appearance'}
        <section>
          {@render heading('appearance')}
          <Row title="Background" words="theme look colour">
            <div class="looks">
              {#each BACKGROUNDS as b (b.id)}
                <button class={{ active: draft.launcher.background === b.id }} aria-pressed={draft.launcher.background === b.id} onclick={() => (draft!.launcher.background = b.id)}>
                  <span class="look"><span class="small-window"><Background kind={b.id} motion={false} /></span></span>
                  {b.label}
                </button>
              {/each}
              <button class={{ active: draft.launcher.background === 'own' }} aria-pressed={draft.launcher.background === 'own'} onclick={ownBackground}>
                <span class="look">
                  {#if plusState.pictures.launcher}<img src={plusState.pictures.launcher} alt="" />{:else}<span class="none"><Icon name={plusState.may('launcher') ? 'image' : 'lock'} size={24} /></span>{/if}
                </span>
                Your own
              </button>
            </div>
            {#if plusState.may('launcher') && plusState.pictures.launcher}
              <div class="own">
                <button class="with-icon" onclick={() => chooser?.choose('launcher')}><Icon name="image" size={15} /> Another picture</button>
                <button class="danger" onclick={() => plusState.setPicture('launcher', null)}>Remove</button>
              </div>
            {/if}
          </Row>
          <Row title="Title screen" text="A picture of your own behind Minecraft's menus. The game shows it from its next start on." words="background wallpaper potent+ menu">
            {#snippet control()}
              {#if !plusState.may('title')}
                <button class="with-icon" onclick={() => nav.show('plus')}><Icon name="lock" size={15} /> Potent+</button>
              {:else}
                <div class="own">
                  {#if plusState.view.title}<button class="danger" onclick={() => plusState.setPicture('title', null)}>Remove</button>{/if}
                  <button class="with-icon" onclick={() => chooser?.choose('title')}><Icon name="image" size={15} /> {plusState.view.title ? 'Another picture' : 'Choose a picture'}</button>
                </div>
              {/if}
            {/snippet}
            {#if plusState.may('title') && plusState.pictures.title}<img class="title-picture" src={plusState.pictures.title} alt="Your title screen" />{/if}
          </Row>
          {#if plusState.pictureError}<p class="note bad">{plusState.pictureError}</p>{/if}
          <PictureChooser bind:this={chooser} onchosen={(place) => place === 'launcher' && (draft!.launcher.background = 'own')} />
          <SwitchRow title="Moving background" text="It stands still by itself while a game runs or another window is in front." words="animation motion" bind:checked={draft.launcher.motion} />
        </section>
      {/if}

      {#if searching || nav.section === 'game'}
        <section>
          {@render heading('game')}
          <p class="muted intro">For every instance that has nothing of its own. "Edit" in an instance changes it only there.</p>
          <Row
            title="Memory"
            text={draft.memory.mode === 'auto' ? `Automatic: ${gib(view?.recommended_memory_mb ?? 2048)}${total ? `, chosen for this computer's ${gib(total)}` : ''}.` : "More doesn't make a lightly modded game faster, and it is missing everywhere else."}
            words="ram allocation"
            errors={wrongIn('memory.max_mb')}
          >
            {#snippet control()}
              <div class="segmented">
                <button class={{ active: draft!.memory.mode === 'auto' }} onclick={() => (draft!.memory.mode = 'auto')}>Automatic</button>
                <button class={{ active: draft!.memory.mode === 'manual' }} onclick={() => (draft!.memory.mode = 'manual')}>My own</button>
              </div>
            {/snippet}
            {#if draft.memory.mode === 'manual'}
              <MemoryPicker bind:value={draft.memory.max_mb} max={maxMemory} recommended={view?.recommended_memory_mb ?? 2048} invalid={wrongIn('memory.max_mb').length > 0} />
            {/if}
          </Row>
          <Row title="Window size" words="resolution width height" errors={wrongIn('display.width', 'display.height')}>
            {#snippet control()}
              <div class="size">
                <input type="number" min="640" bind:value={draft!.display.width} aria-label="Width" aria-invalid={wrongIn('display.width').length > 0} /> ×
                <input type="number" min="480" bind:value={draft!.display.height} aria-label="Height" aria-invalid={wrongIn('display.height').length > 0} />
              </div>
            {/snippet}
            <div class="sizes">
              {#each SIZES as [width, height] (width)}
                <button class={{ active: draft.display.width === width && draft.display.height === height }} onclick={() => Object.assign(draft!.display, { width, height })}>{width}×{height}</button>
              {/each}
            </div>
          </Row>
          <SwitchRow title="Start in fullscreen" bind:checked={draft.display.fullscreen} />
        </section>
      {/if}

      {#if searching || nav.section === 'graphics'}
        <section>
          {@render heading('graphics')}
          <p class="muted intro">With Potent Client, the frame limit, VSync and fullscreen also change while you play.</p>
          <Row title="Preset" words="fps performance battery">
            <div class="cards three">
              {#each PRESETS as p (p.id)}
                <button class={{ active: draft.preset === p.id }} aria-pressed={draft.preset === p.id} onclick={() => applyPreset(p.id)}>
                  <strong>{p.label}</strong><span class="muted">{p.text}</span>
                </button>
              {/each}
            </div>
          </Row>
          <Row title="Renderer" words="vulkan opengl potent wgpu graphics" errors={wrongIn('graphics.backend')}>
            <div class="cards">
              {#each BACKENDS as b (b.id)}
                <button class={{ active: draft.graphics.backend === b.id }} aria-pressed={draft.graphics.backend === b.id} onclick={() => (draft!.graphics.backend = b.id)}>
                  <strong>{b.label} {#if b.id === 'potent_wgpu'}<span class="badge warn">Experimental</span>{/if}</strong>
                  <span class="muted">{b.text}</span>
                  {#if b.id === 'vulkan' && device}
                    {#if device.device_type === 'cpu'}
                      <span class="badge warn">Only a software renderer was found</span>
                    {:else if device.meets_minecraft_vulkan}
                      <span class="badge ok">Your {shortDeviceName(device.name)} can do it</span>
                    {:else}
                      <span class="badge warn" title={device.missing.join(', ')}>Your graphics device lacks something it needs</span>
                    {/if}
                  {/if}
                </button>
              {/each}
            </div>
          </Row>
          <SwitchRow
            title="Draw the world faster"
            text="Potent Client builds the world with several fast shortcuts and leaves out what you can't see: sides of blocks that face away from you and, with the Potent renderer on Minecraft 26.3 and newer, what is hidden behind something else. Turn it off if anything in the world looks wrong."
            words="fps culling"
            bind:checked={draft.graphics.faster_world}
          />
          <SwitchRow title="VSync" text="No tearing, but a little more input lag." bind:checked={draft.graphics.vsync} />
          <Row title="Limit the frame rate" text={draft.graphics.fps_limit % 10 ? `Without the Potent Client mod, Minecraft rounds this down to ${draft.graphics.fps_limit - (draft.graphics.fps_limit % 10)}.` : 'Saves power and keeps the computer quieter.'} words="fps limit" errors={wrongIn('graphics.fps_limit')}>
            {#snippet control()}
              <div class="size">
                {#if draft!.graphics.fps_limit !== 0}
                  <input type="number" min="10" max="260" bind:value={draft!.graphics.fps_limit} aria-label="Frames per second" aria-invalid={wrongIn('graphics.fps_limit').length > 0} /> FPS
                {/if}
                <div class="segmented">
                  <button class={{ active: draft!.graphics.fps_limit === 0 }} onclick={() => (draft!.graphics.fps_limit = 0)}>No limit</button>
                  <button class={{ active: draft!.graphics.fps_limit !== 0 }} onclick={() => (draft!.graphics.fps_limit ||= 144)}>Limit</button>
                </div>
              </div>
            {/snippet}
          </Row>
        </section>
      {/if}

      {#if searching || nav.section === 'java'}
        <section>
          {@render heading('java')}
          <Row title="Java" text={draft.java.path === null ? 'Automatic: each Minecraft version gets the Java it needs from Mojang.' : 'The same one for every Minecraft version. Too old a Java can keep new versions from starting.'} words="runtime jre path" errors={wrongIn('java.path')}>
            {#snippet control()}
              <div class="segmented">
                <button class={{ active: draft!.java.path === null }} onclick={() => (draft!.java.path = null)}>Automatic</button>
                <button class={{ active: draft!.java.path !== null }} onclick={() => (draft!.java.path ??= javaPath.trim() || javas.data?.[0]?.path || '')}>My own</button>
              </div>
            {/snippet}
            {#if draft.java.path !== null}
              {#each javas.data ?? [] as j (j.path)}
                <label class="java">
                  <input
                    type="radio"
                    name="java-path"
                    checked={draft.java.path === j.path}
                    onchange={() => {
                      draft!.java.path = j.path;
                      javaPath = j.path;
                    }}
                  />
                  <span><strong>Java {j.version}</strong> <span class="muted">{j.vendor ?? 'Unknown vendor'} · {j.source}</span><br /><span class="mono faint">{j.path}</span></span>
                </label>
              {:else}
                <p class="muted">{javas.loading ? 'Looking for Java on this computer…' : 'No Java was found on this computer. Enter where it is, or use Automatic.'}</p>
              {/each}
              <div class="path">
                <input type="text" placeholder="/path/to/bin/java" bind:value={javaPath} aria-label="Path to a Java program" aria-invalid={javaCheck?.ok === false} />
                <button onclick={checkJava} disabled={!javaPath.trim()}>Check and use</button>
                <button class="ghost" onclick={() => javas.load()} disabled={javas.loading}>Search again</button>
              </div>
              {#if javaCheck}<p class={javaCheck.ok ? 'good' : 'bad'}>{javaCheck.text}</p>{/if}
            {/if}
          </Row>
          <Row title="JVM arguments" text={draft.java.jvm_args_mode === 'recommended' ? "What Mojang recommends in the version's own files." : 'Separated by spaces. Memory comes from the memory setting, not from -Xmx or -Xms.'} words="flags garbage" errors={wrongIn('java.custom_jvm_args')}>
            {#snippet control()}
              <div class="segmented">
                <button class={{ active: draft!.java.jvm_args_mode === 'recommended' }} onclick={() => (draft!.java.jvm_args_mode = 'recommended')}>Recommended</button>
                <button class={{ active: draft!.java.jvm_args_mode === 'custom' }} onclick={() => (draft!.java.jvm_args_mode = 'custom')}>My own</button>
              </div>
            {/snippet}
            {#if draft.java.jvm_args_mode === 'custom'}
              <textarea rows="3" class="mono" bind:value={draft.java.custom_jvm_args} placeholder={view?.recommended_jvm_args.join(' ')} aria-label="JVM arguments"></textarea>
            {/if}
          </Row>
        </section>
      {/if}

      {#if searching || nav.section === 'accounts'}
        <section>
          {@render heading('accounts')}
          <Row title={account?.name ?? 'Not signed in'} text={account ? (account.needs_sign_in ? 'Microsoft asks to sign in again.' : 'This account plays.') : 'Sign in with the Microsoft account that owns Minecraft: Java Edition.'} words="account microsoft sign in out switch">
            {#snippet control()}
              <div class="size">
                {#if account}<SkinFace {account} size={36} />{/if}
                <button class={{ primary: !account }} onclick={() => (account ? (accountsState.dialogOpen = true) : accountsState.signIn())}>{account ? 'Manage accounts' : 'Sign in'}</button>
              </div>
            {/snippet}
          </Row>
          <Row title="How it is kept" text="You sign in on Microsoft's own page, so the launcher never sees your password. The sign-in is in your system's secure storage, and signing out deletes it." words="password security privacy token" />
        </section>
      {/if}

      {#if searching || nav.section === 'storage'}
        <section>
          {@render heading('storage')}
          <SettingsStorage />
          <Row title="Logs to keep" text="Older ones are deleted when a game starts." words="log retention" errors={wrongIn('launcher.kept_logs')}>
            {#snippet control()}<input type="number" min="1" max="1000" bind:value={draft!.launcher.kept_logs} aria-label="Logs to keep" />{/snippet}
          </Row>
        </section>
      {/if}

      {#if searching || nav.section === 'network'}
        <section>
          {@render heading('network')}
          <Row
            title="Downloads at the same time"
            text={draft.launcher.parallel_downloads === 0 ? 'The launcher chooses. Fewer can help if other things on your network become slow.' : 'More can be faster; fewer leave more for others on your network.'}
            words="parallel speed connections"
            errors={wrongIn('launcher.parallel_downloads')}
          >
            {#snippet control()}
              <div class="size">
                {#if draft!.launcher.parallel_downloads !== 0}<input type="number" min="1" max="64" bind:value={draft!.launcher.parallel_downloads} aria-label="Downloads at the same time" />{/if}
                <div class="segmented">
                  <button class={{ active: draft!.launcher.parallel_downloads === 0 }} onclick={() => (draft!.launcher.parallel_downloads = 0)}>Automatic</button>
                  <button class={{ active: draft!.launcher.parallel_downloads !== 0 }} onclick={() => (draft!.launcher.parallel_downloads ||= 16)}>My own</button>
                </div>
              </div>
            {/snippet}
          </Row>
        </section>
      {/if}

      {#if searching || nav.section === 'system'}
        <section>
          {@render heading('system')}
          <SettingsSystem />
        </section>
      {/if}

      {#if searching || nav.section === 'about'}
        <section>
          {@render heading('about')}
          <Row title="Potent Client" text="A Minecraft: Java Edition launcher and client, written in Rust. It is still in development." words="version">
            {#snippet control()}<Logo size={52} />{/snippet}
            {#if appState.data}
              <dl class="kv">
                <dt>Launcher</dt>
                <dd>{appState.data.launcher_version}</dd>
                <dt>Client mod</dt>
                <dd>{appState.data.client_mod ? `${appState.data.client_mod.version}, for Minecraft ${appState.data.client_mod.minecraft.join(', ')}` : 'Missing in this build'}</dd>
              </dl>
            {/if}
          </Row>
          {#if appState.data?.updates}
            <Row title="Updates" text={updateText} words="version new" errors={updateState.error ? [updateState.error] : []}>
              {#snippet control()}
                {#if updateState.found}
                  <button class="primary" onclick={() => (updateState.dialogOpen = true)}>Show</button>
                {:else}
                  <button disabled={updateState.phase !== 'idle'} onclick={() => updateState.check()}>Look now</button>
                {/if}
              {/snippet}
            </Row>
          {:else}
            <Row title="Updates" text="This build doesn't look for newer versions, because there is no place where they are published yet." words="version new" />
          {/if}
          <Row title="Open source" text="Everything of ours that runs on your computer can be read on GitHub: the launcher, the client and the renderer. Your password never gets here, and your sign-in only goes to Microsoft, Xbox and Minecraft." words="code github safe account steal licence">
            {#snippet control()}<button class="with-icon" onclick={() => gameState.run(api.openLink(GITHUB))}><Icon name="github" size={16} /> GitHub</button>{/snippet}
          </Row>
          <Row title="Libraries inside" text="The work of others that the launcher is built with, and their licences." words="licence license open source credits">
            {#snippet control()}<button onclick={() => (licencesOpen = true)}>Show</button>{/snippet}
          </Row>
          <Row title="Playing needs an account" text="A Microsoft account that owns Minecraft. There is no offline mode." />
          <Row title="Where files come from" text="Minecraft comes straight from Mojang, Fabric from its own server, and what you add in Browse from Modrinth. Everything is checked against their checksums." />
          <Row title="Not an official Minecraft product" text="Not approved by or associated with Mojang or Microsoft." words="legal" />
        </section>
      {/if}
    {/if}
  </div>
</div>

<LicencesDialog open={licencesOpen} onclose={() => (licencesOpen = false)} />

{#if message}
  <p class={['toast', { bad: message.bad }]} role={message.bad ? 'alert' : 'status'}><Icon name={message.bad ? 'alert' : 'check'} size={16} /> {message.text}</p>
{/if}

<style>
  .settings {
    height: 100%;
    max-width: 1130px;
    margin: 0 auto;
    display: grid;
    grid-template-columns: 208px minmax(0, 1fr);
    gap: 18px;
    padding: 10px 28px 0;
  }

  aside {
    display: flex;
    flex-direction: column;
    gap: 12px;
    min-height: 0;
    overflow-y: auto;
    padding-bottom: 16px;
  }

  .search {
    position: relative;
  }

  .search :global(svg) {
    position: absolute;
    left: 12px;
    top: 11px;
    color: var(--muted);
  }

  .search input {
    width: 100%;
    height: 38px;
    padding-left: 36px;
    border-radius: 8px;
    background: var(--bg);
  }

  .sections {
    display: flex;
    flex-direction: column;
    gap: 3px;
  }

  .sections button {
    display: flex;
    align-items: center;
    gap: 11px;
    padding: 9px 13px;
    border: none;
    border-radius: 8px;
    background: transparent;
    color: var(--muted);
    font-weight: 700;
    text-align: left;
  }

  .sections button:hover {
    color: var(--text);
    background: rgba(255, 255, 255, 0.05);
  }

  .sections button.active {
    color: #fff;
    background: var(--surface-3);
    box-shadow: inset 0 0 0 1px rgba(168, 85, 247, 0.4);
  }

  .sections .active :global(svg) {
    color: var(--accent-bright);
  }

  .pane {
    display: flex;
    flex-direction: column;
    gap: 16px;
    min-height: 0;
    overflow-y: auto;
    padding: 0 6px 30px 0;
  }

  section {
    padding: 18px 24px 8px;
    border-radius: var(--radius-lg);
    background: var(--surface);
    border: 1px solid var(--border);
  }

  /* While searching, sections without a fitting row are hidden, and so are texts between the rows. */
  section:not(:has([data-row])) {
    display: none;
  }

  h2 {
    margin-bottom: 4px;
    font-size: 21px;
    font-weight: 700;
    letter-spacing: -0.01em;
  }

  h2 :global(svg) {
    color: var(--accent-bright);
  }

  .intro {
    margin-bottom: 4px;
    font-size: 13px;
  }

  .none {
    padding: 50px 0;
    text-align: center;
  }

  select {
    height: 38px;
    border-radius: 7px;
  }

  input[type='number'] {
    width: 92px;
  }

  .segmented {
    flex-shrink: 0;
  }

  .segmented button {
    white-space: nowrap;
  }

  .size {
    display: flex;
    align-items: center;
    flex-shrink: 0;
    gap: 9px;
  }

  .sizes {
    display: flex;
    flex-wrap: wrap;
    gap: 7px;
  }

  .sizes button {
    padding: 4px 12px;
    border-radius: 999px;
    font-size: 12.5px;
  }

  .sizes button.active,
  .cards button.active {
    border-color: var(--accent);
    background: var(--accent-soft);
  }

  .cards {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 10px;
  }

  .cards.three {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }

  .cards button {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    gap: 5px;
    padding: 12px 14px;
    border-radius: 8px;
    text-align: left;
  }

  .cards .muted {
    font-size: 12.5px;
    line-height: 1.45;
  }

  .looks {
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    gap: 12px;
  }

  .looks button {
    display: flex;
    flex-direction: column;
    gap: 8px;
    padding: 6px 6px 9px;
    border-radius: 10px;
    font-weight: 700;
    text-align: center;
  }

  .looks button.active {
    border-color: var(--accent-bright);
    box-shadow: 0 0 0 1px var(--accent-bright);
  }

  .look img,
  .none {
    position: absolute;
    inset: 0;
    width: 100%;
    height: 100%;
    object-fit: cover;
  }

  .none {
    display: grid;
    place-items: center;
    background: var(--surface-3);
    color: var(--muted);
  }

  .own {
    display: flex;
    gap: 8px;
  }

  .title-picture {
    width: 300px;
    aspect-ratio: 16 / 9;
    object-fit: cover;
    border-radius: 8px;
  }

  .look {
    position: relative;
    display: block;
    width: 100%;
    aspect-ratio: 16 / 10;
    overflow: hidden;
    border-radius: 7px;
  }

  /* The real background, painted large and shown small. */
  .small-window {
    position: absolute;
    left: 0;
    top: 0;
    width: 400%;
    height: 400%;
    transform: scale(0.25);
    transform-origin: 0 0;
  }

  .java {
    display: flex;
    align-items: flex-start;
    gap: 10px;
    overflow-wrap: anywhere;
  }

  .java input {
    margin-top: 4px;
  }

  .path {
    display: flex;
    gap: 8px;
  }

  .path input {
    flex: 1;
  }

  textarea {
    width: 100%;
    resize: vertical;
  }

  .kv {
    margin: 0;
  }

  .good {
    color: var(--accent-bright);
  }

  .bad,
  .danger {
    color: var(--danger);
  }

  .toast {
    position: fixed;
    right: 20px;
    bottom: 60px;
    z-index: 5;
    display: flex;
    align-items: center;
    gap: 9px;
    max-width: 460px;
    padding: 10px 16px 10px 13px;
    border-radius: 8px;
    font-weight: 700;
    background: var(--surface-2);
    border: 1px solid var(--border);
    animation: toast 0.22s var(--ease);
  }

  .toast.bad {
    border-color: var(--danger);
  }

  @keyframes toast {
    from {
      opacity: 0;
      transform: translateY(8px);
    }
  }
</style>

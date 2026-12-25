import { api, errorMessage, watchAccounts, watchGame } from './api';
import { Loadable } from './loadable.svelte';
import type {
  Account,
  AccountsView,
  AppInfo,
  Choices,
  ContentKind,
  GameStatus,
  GpuReport,
  InstalledVersion,
  Instance,
  Settings,
  SettingsView,
  VersionCatalog,
} from './types';

export type Page = 'home' | 'instances' | 'browse' | 'friends' | 'create' | 'plus' | 'settings';

/** Where the player is in the launcher. */
class NavState {
  page: Page = $state('home');
  /** The instance whose details are open. */
  instance: string | null = $state(null);
  /** What Browse shows, and the instance it adds to. */
  kind: ContentKind = $state('mod');
  target: string | null = $state(null);
  section: string = $state('general');
  /** Pages fade in when you switch to them, but not at startup: the first screen appears at once. */
  switched = $state(false);
  /** What is looked for in Browse. */
  text = $state('');
  category = $state('');

  show(page: Page) {
    this.switched = true;
    this.page = page;
  }

  details(id: string) {
    this.instance = id;
    this.show('instances');
  }

  browse(kind: ContentKind, target: string, text = '') {
    this.kind = kind;
    this.text = text;
    this.category = '';
    this.target = target;
    this.show('browse');
  }

  settings(section: string) {
    this.section = section;
    this.show('settings');
  }
}

export const nav = new NavState();

interface Question {
  title: string;
  text: string;
  action: string;
}

/** Questions before something is taken away. */
class ConfirmState {
  question: Question | null = $state.raw(null);
  #answer: (yes: boolean) => void = () => {};

  /** Ask, unless the settings say otherwise. `always` is for what can't be taken back. */
  ask(question: Question, always = false): Promise<boolean> {
    if (!always && settingsState.view?.settings.launcher.confirm_actions === false) return Promise.resolve(true);
    this.#answer(false);
    this.question = question;
    return new Promise((resolve) => (this.#answer = resolve));
  }

  answer(yes: boolean) {
    this.question = null;
    this.#answer(yes);
    this.#answer = () => {};
  }
}

export const confirmState = new ConfirmState();

/** Saved settings, shared by every page. */
class SettingsState {
  view: SettingsView | null = $state(null);
  error: string | null = $state(null);

  async load(): Promise<void> {
    try {
      this.view = await api.getSettings();
      this.error = null;
    } catch (e) {
      this.error = errorMessage(e);
    }
  }

  /** Save and adopt the result. Throws with the backend's message if the settings are invalid. */
  async save(settings: Settings): Promise<SettingsView> {
    this.view = await api.saveSettings(settings);
    return this.view;
  }

  /** Change something in the saved settings. */
  async update(change: (settings: Settings) => void): Promise<void> {
    if (!this.view) return;
    const next = plain(this.view.settings);
    change(next);
    await this.save(next);
  }

  async reset(): Promise<SettingsView> {
    this.view = await api.resetSettings();
    return this.view;
  }
}

export const settingsState = new SettingsState();

export const appState = new Loadable<AppInfo>(() => api.appInfo());

/** Every Minecraft version. */
export const catalogState = new Loadable<VersionCatalog>((refresh) => api.versions(refresh));

/** The accounts and the sign-in that may be going on. */
class AccountsState {
  view: AccountsView | null = $state.raw(null);
  /** Skins as `data:` addresses, by account id. Missing until loaded. */
  skins: Record<string, string> = $state({});
  /** The browser page is open and the launcher waits for it. */
  signingIn = $state(false);
  /** Why the last sign-in, switch or sign-out failed. */
  error: string | null = $state(null);
  dialogOpen = $state(false);
  active: Account | null = $derived(this.view?.accounts.find((a) => a.id === this.view?.active) ?? null);
  #attempt = 0;
  #skinUrls: Record<string, string> = {};
  /** When to ask again for a skin that couldn't be loaded, in seconds. */
  static readonly #RETRY = [2, 8, 30, 120];

  #adopt(view: AccountsView) {
    this.view = view;
    for (const { id, skin } of view.accounts) {
      if (!skin || this.#skinUrls[id] === skin.url) continue;
      this.#skinUrls[id] = skin.url;
      this.#loadSkin(id, skin.url, 0);
    }
  }

  #loadSkin(id: string, url: string, failures: number) {
    const again = () => {
      const seconds = AccountsState.#RETRY[failures];
      // Only a picture. Without a connection, the next time the accounts are loaded is soon enough.
      if (seconds === undefined) delete this.#skinUrls[id];
      else setTimeout(() => this.#skinUrls[id] === url && this.#loadSkin(id, url, failures + 1), seconds * 1000);
    };
    api.accountSkin(id).then((picture) => {
      if (this.#skinUrls[id] !== url) return;
      if (picture) this.skins[id] = picture;
      else again();
    }, again);
  }

  async #change(work: Promise<AccountsView>): Promise<void> {
    this.error = null;
    try {
      this.#adopt(await work);
    } catch (e) {
      this.error = errorMessage(e);
    }
  }

  load = () => this.#change(api.accounts());

  start(): void {
    void this.load();
    watchAccounts((event) => {
      if (event === 'changed') void this.load();
      else if (!this.signingIn) void this.signIn();
    }).catch((e) => (this.error = errorMessage(e)));
  }

  select = (id: string) => this.#change(api.selectAccount(id));
  signOut = (id: string) => this.#change(api.signOut(id));

  /** Send the user to Microsoft's page and wait until they are done there. */
  async signIn(): Promise<void> {
    const attempt = ++this.#attempt;
    this.dialogOpen = true;
    this.error = null;
    this.signingIn = true;
    try {
      await api.startSignIn();
      const view = await api.finishSignIn();
      this.#adopt(view);
      // "Sign in again" is done.
      if (gameState.status.error) gameState.dismiss();
      if (attempt === this.#attempt && !view.notice) this.dialogOpen = false;
    } catch (e) {
      if (attempt === this.#attempt) this.error = errorMessage(e);
    } finally {
      if (attempt === this.#attempt) this.signingIn = false;
    }
  }

  cancelSignIn(): void {
    this.#attempt++;
    this.signingIn = false;
    void api.cancelSignIn().catch(() => {});
  }
}

export const accountsState = new AccountsState();

class InstancesState {
  /** Null until loaded. */
  list: Instance[] | null = $state.raw(null);
  error: string | null = $state(null);
  /** The most played one first; without any play time, the one played last. */
  byPlayTime: Instance[] = $derived(
    [...(this.list ?? [])].sort(
      (a, b) =>
        b.seconds_played - a.seconds_played ||
        (b.last_played ?? 0) - (a.last_played ?? 0) ||
        b.created_at - a.created_at,
    ),
  );

  async load(): Promise<void> {
    try {
      this.list = await api.instances();
      this.error = null;
    } catch (e) {
      this.error = errorMessage(e);
    }
  }

  find(id: string | null): Instance | null {
    return this.list?.find((instance) => instance.id === id) ?? null;
  }

  async create(choices: Choices): Promise<Instance> {
    const made = await api.createInstance(choices);
    await this.load();
    return made;
  }

  async edit(id: string, choices: Choices): Promise<void> {
    await api.editInstance(id, choices);
    await this.load();
  }

  async remove(id: string): Promise<void> {
    await api.removeInstance(id);
    await this.load();
  }
}

export const instancesState = new InstancesState();

const outcome = ({ error, report, last_exit }: GameStatus) => JSON.stringify([error, report, last_exit]);

/** What the launcher does with the game, and which versions are installed. */
class GameState {
  status: GameStatus = $state.raw({ activity: { state: 'idle' }, instance: null, error: null, report: null, last_exit: null });
  /** Null until loaded. */
  installed: InstalledVersion[] | null = $state.raw(null);
  /** Why a button had no effect. */
  refusal: string | null = $state(null);
  busy = $derived(this.status.activity.state !== 'idle');
  running = $derived(this.status.activity.state === 'running');

  start(): void {
    void this.loadInstalled();
    watchGame((status) => {
      const before = this.status;
      this.status = status;
      const now = status.activity.state;
      // Gone at once, not only when the new list is there.
      const { report } = status;
      if (report?.job === 'removed' && this.installed?.some((v) => v.version === report.version)) {
        this.installed = this.installed.filter((v) => v.version !== report.version);
      }
      // A short job can be over before its start was seen: then only the outcome tells.
      const changed = before.activity.state !== now || outcome(before) !== outcome(status);
      if (changed && (now === 'idle' || now === 'running')) {
        void this.loadInstalled();
        // When it was played, and how long.
        void instancesState.load();
      }
      // A start may have found out that an account has to sign in again.
      if (changed && now === 'idle') void accountsState.load();
    }).catch((e) => (this.refusal = errorMessage(e)));
  }

  async loadInstalled(): Promise<void> {
    try {
      this.installed = await api.installedVersions();
    } catch (e) {
      this.refusal = errorMessage(e);
    }
  }

  /** The name of what a message or a running job is about. */
  get subject(): string | null {
    return instancesState.find(this.status.instance)?.name ?? null;
  }

  /** Do something with the game or a version, and keep the reason if that is refused. */
  async run(work: Promise<void>): Promise<void> {
    this.refusal = null;
    try {
      await work;
    } catch (e) {
      this.refusal = errorMessage(e);
    }
  }

  dismiss(): void {
    this.refusal = null;
    if (this.status.error || this.status.report || this.status.last_exit) void this.run(api.dismissGameMessage());
  }
}

export const gameState = new GameState();

/** GPU report, shown in the settings. Detected once per session unless refreshed. */
export const gpuState = new Loadable<GpuReport>((refresh) => api.gpuReport(refresh));

/** A plain, deep copy of reactive state, safe to send over IPC or edit separately. */
export function plain<T>(value: T): T {
  return structuredClone($state.snapshot(value)) as T;
}

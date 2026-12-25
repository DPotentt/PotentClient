// Typed wrappers around the launcher's IPC commands (launcher/src-tauri/src/commands.rs).

import { invoke } from '@tauri-apps/api/core';
import { listen } from '@tauri-apps/api/event';
import type {
  AccountEvent,
  AccountsView,
  AppInfo,
  Chat,
  Choices,
  ContentItem,
  ContentKind,
  ContentProblem,
  ContentUpdate,
  Fetched,
  Folder,
  FriendAction,
  FriendsView,
  GameFile,
  GameStatus,
  GpuReport,
  InstalledVersion,
  Instance,
  JavaInstall,
  Licences,
  LogFile,
  LogPart,
  ModrinthHit,
  ModrinthInstalled,
  ModrinthSearch,
  ModuleChange,
  ModulesView,
  NewsItem,
  NewVersion,
  PatchNote,
  Place,
  PlusAction,
  PlusDone,
  PlusView,
  Preset,
  Settings,
  SettingsCheck,
  SettingsView,
  Storage,
  SystemInfo,
  VersionCatalog,
  VersionDetails,
} from './types';

/** Turn whatever a failed call rejected with into an Error with a readable message. */
export function errorMessage(e: unknown): string {
  if (typeof e === 'string') return e;
  if (e instanceof Error) return e.message;
  return JSON.stringify(e);
}

/** True inside the desktop app. False in the development preview (launcher/preview). */
const inTauri = typeof window !== 'undefined' && '__TAURI_INTERNALS__' in window;

async function call<T>(command: string, args?: Record<string, unknown>): Promise<T> {
  if (!inTauri) return previewCall<T>(command, args);
  try {
    return await invoke<T>(command, args);
  } catch (e) {
    throw new Error(errorMessage(e));
  }
}

/** Development preview: the same commands over HTTP, answered by the real launcher core. */
async function previewCall<T>(command: string, args?: Record<string, unknown>): Promise<T> {
  const response = await fetch(`/ipc/${command}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-Potent-Preview': '1' },
    body: JSON.stringify(args ?? {}),
  });
  const body: unknown = await response.json();
  if (!response.ok) throw new Error(errorMessage(body));
  return body as T;
}

export const api = {
  uiReady: (marks: [string, number][]) => call<number | null>('ui_ready', { marks }),
  appInfo: () => call<AppInfo>('app_info'),
  getSettings: () => call<SettingsView>('get_settings'),
  checkSettings: (settings: Settings) => call<SettingsCheck>('check_settings', { settings }),
  saveSettings: (settings: Settings) => call<SettingsView>('save_settings', { settings }),
  resetSettings: () => call<SettingsView>('reset_settings'),
  presetSettings: (settings: Settings, preset: Preset) => call<Settings>('preset_settings', { settings, preset }),
  versions: (refresh = false) => call<VersionCatalog>('versions', { refresh }),
  versionDetails: (id: string) => call<VersionDetails>('version_details', { id }),
  news: (refresh = false) => call<Fetched<NewsItem[]>>('news', { refresh }),
  patchNotes: (refresh = false) => call<Fetched<PatchNote[]>>('patch_notes', { refresh }),
  systemInfo: () => call<SystemInfo>('system_info'),
  javaInstalls: () => call<JavaInstall[]>('java_installs'),
  inspectJava: (path: string) => call<JavaInstall>('inspect_java', { path }),
  gpuReport: (refresh = false) => call<GpuReport>('gpu_report', { refresh }),
  accounts: () => call<AccountsView>('accounts'),
  /** Open Microsoft's sign-in page. Then call `finishSignIn`, which waits for the user. */
  startSignIn: async () => {
    // The desktop app opens the page itself. The preview leaves that to this page.
    const page = await call<string | null>('start_sign_in');
    if (page) window.open(page, '_blank', 'noopener');
  },
  finishSignIn: () => call<AccountsView>('finish_sign_in'),
  cancelSignIn: () => call<void>('cancel_sign_in'),
  selectAccount: (id: string) => call<AccountsView>('select_account', { id }),
  signOut: (id: string) => call<AccountsView>('sign_out', { id }),
  accountSkin: (id: string) => call<string | null>('account_skin', { id }),
  friends: () => call<FriendsView>('friends'),
  friendChat: (id: string, more: boolean) => call<Chat>('friend_chat', { id, more }),
  sendToFriend: (id: string, text: string) => call<void>('send_to_friend', { id, text }),
  changeFriends: (action: FriendAction) => call<void>('change_friends', { action }),
  deleteFriends: () => call<SettingsView>('delete_friends'),
  friendSkin: (id: string) => call<string | null>('friend_skin', { id }),
  modules: () => call<ModulesView>('modules'),
  checkModules: () => call<void>('check_modules'),
  /** Have the AI make a module, or change the one with that id. */
  wishModule: (text: string, id: string | null) => call<{ says: string; module: string | null }>('wish_module', { text, id }),
  changeModule: (id: string, change: ModuleChange) => call<void>('change_module', { id, change }),
  plus: () => call<PlusView>('plus'),
  checkPlus: (signIn: boolean) => call<void>('check_plus', inTauri ? { signIn } : { sign_in: signIn }),
  changePlus: async (action: PlusAction) => {
    const done = await call<PlusDone>('change_plus', { action });
    if (done.open) window.open(done.open, '_blank', 'noopener');
    return done;
  },
  /** One of the player's own backgrounds as a `data:` address. */
  picture: (place: Place) => call<string | null>('picture', { place }),
  /** `picture` is base64: a PNG for the title screen, a JPEG for the launcher. */
  setPicture: (place: Place, picture: string | null) => call<void>('set_picture', { place, picture }),
  gameStatus: () => call<GameStatus>('game_status'),
  dismissGameMessage: () => call<void>('dismiss_game_message'),
  installedVersions: () => call<InstalledVersion[]>('installed_versions'),
  instances: () => call<Instance[]>('instances'),
  createInstance: (choices: Choices) => call<Instance>('create_instance', { choices }),
  editInstance: (id: string, choices: Choices) => call<Instance>('edit_instance', { id, choices }),
  removeInstance: (id: string) => call<void>('remove_instance', { id }),
  playInstance: (id: string) => call<void>('play_instance', { id }),
  installInstance: (id: string) => call<void>('install_instance', { id }),
  content: (id: string) => call<ContentItem[]>('content', { id }),
  setContentEnabled: (id: string, { kind, file }: Pick<ContentItem, 'kind' | 'file'>, enabled: boolean) =>
    call<ContentItem[]>('set_content_enabled', { id, kind, file, enabled }),
  removeContent: (id: string, { kind, file }: ContentItem) => call<ContentItem[]>('remove_content', { id, kind, file }),
  contentProblems: (id: string) => call<ContentProblem[]>('content_problems', { id }),
  contentUpdates: (id: string) => call<ContentUpdate[]>('content_updates', { id }),
  updateContent: (id: string, updates: ContentUpdate[]) =>
    call<ContentUpdate[]>('update_content', { id, files: updates.map(({ kind, file }) => [kind, file]) }),
  searchModrinth: (search: ModrinthSearch) =>
    call<{ hits: ModrinthHit[]; total_hits: number }>('search_modrinth', { search }),
  installFromModrinth: (id: string, kind: ContentKind, project: string) =>
    call<ModrinthInstalled>('install_from_modrinth', { id, kind, project }),
  logs: () => call<LogFile[]>('logs'),
  /** What a log says from a place on, or its end. */
  readLog: (name: string, from: number | null) => call<LogPart>('read_log', { name, from }),
  openConsole: async () => {
    if (inTauri) await call<void>('open_console');
    else window.open('/console.html', 'console', 'width=920,height=560');
  },
  storage: () => call<Storage>('storage'),
  clearCache: () => call<number>('clear_cache'),
  clearLogs: () => call<number>('clear_logs'),
  repairVersion: (version: string) => call<void>('repair_version', { version }),
  updateFabric: (version: string) => call<void>('update_fabric', { version }),
  removeVersion: (version: string) => call<void>('remove_version', { version }),
  cancelInstall: () => call<void>('cancel_install'),
  stopGame: (force: boolean) => call<void>('stop_game', { force }),
  crashReport: () => call<string>('crash_report'),
  forgetLauncherCrash: () => call<void>('forget_launcher_crash'),
  checkUpdate: () => call<NewVersion | null>('check_update'),
  installUpdate: () => call<'restart' | 'close'>('install_update'),
  updateLoaded: () => call<number>('update_loaded'),
  restart: () => call<void>('restart'),
  licences: async () => JSON.parse(await call<string>('licences')) as Licences,
  openLink: (url: string) => call<void>('open_link', { url }),
  openFolder: (folder: Folder, instance?: string) => call<void>('open_folder', { folder, instance: instance ?? null }),
  openGameFile: (file: GameFile) => call<void>('open_game_file', { file }),
};

/** Follow what the player does with the accounts in the running game. Not in the preview, whose game does nothing. */
export async function watchAccounts(on: (event: AccountEvent) => void): Promise<void> {
  if (inTauri) await listen<AccountEvent>('accounts', (event) => on(event.payload));
}

/** Follow the friends: first how it is now, then every change. */
export const watchFriends = (show: (view: FriendsView) => void) => follow('friends', api.friends, show);

/** Follow the player's modules. */
export const watchModules = (show: (view: ModulesView) => void) => follow('modules', api.modules, show);

/** Follow Potent+. */
export const watchPlus = (show: (view: PlusView) => void) => follow('plus', api.plus, show);

async function follow<T extends { version: number }>(event: string, now: () => Promise<T>, show: (view: T) => void): Promise<void> {
  let version = -1;
  const adopt = (view: T) => {
    if (view.version <= version) return;
    version = view.version;
    show(view);
  };
  if (inTauri) {
    await listen<T>(event, ({ payload }) => adopt(payload));
    adopt(await now());
    return;
  }
  const poll = async () => {
    await now().then(adopt, () => {});
    setTimeout(poll, 300);
  };
  await poll();
}

/** Follow what the launcher does with the game: first the current status, then every change. */
export async function watchGame(show: (status: GameStatus) => void): Promise<void> {
  if (inTauri) {
    let changed = false;
    await listen<GameStatus>('game-status', (event) => {
      changed = true;
      show(event.payload);
    });
    const now = await api.gameStatus();
    // An event that came in the meantime is newer.
    if (!changed) show(now);
    return;
  }
  const poll = async () => {
    await api.gameStatus().then(show, () => {});
    setTimeout(poll, 300);
  };
  await poll();
}

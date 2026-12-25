// TypeScript mirrors of the Rust types sent over IPC (serde field names, snake_case).
// Source of truth: shared/src/settings.rs and launcher/core/src/*.rs.

export type Loader = 'fabric' | 'vanilla';
export type JvmArgsMode = 'recommended' | 'custom';
export type MemoryMode = 'auto' | 'manual';
export type GraphicsBackend = 'auto' | 'vulkan' | 'opengl' | 'potent_wgpu';
export type Preset = 'max_fps' | 'balanced' | 'battery_saver' | 'custom';

export interface Settings {
  schema_version: number;
  /** Version, loader and mod belong to the instances; these are from before there were any. */
  game: { version: string | null; loader: Loader; client_mod: boolean; show_snapshots: boolean };
  java: { path: string | null; jvm_args_mode: JvmArgsMode; custom_jvm_args: string };
  memory: { mode: MemoryMode; max_mb: number };
  display: { width: number; height: number; fullscreen: boolean };
  graphics: { backend: GraphicsBackend; faster_world: boolean; fps_limit: number; vsync: boolean };
  preset: Preset;
  launcher: LauncherSettings;
}

export type Background = 'end' | 'cave' | 'hexagons' | 'mountains' | 'waves' | 'plain' | 'own';

/** How the launcher itself looks and behaves. */
export interface LauncherSettings {
  on_game_start: 'keep' | 'minimize' | 'hide';
  front_after_game: boolean;
  quit_after_game: boolean;
  open_console: boolean;
  close_console: boolean;
  confirm_actions: boolean;
  background: Background;
  motion: boolean;
  kept_logs: number;
  /** 0 lets the launcher choose. */
  parallel_downloads: number;
  look_for_updates: boolean;
  friends: boolean;
  discord: boolean;
}

/** What Potent+ gives, or the server gives to everybody. */
export type Perk = 'bottle' | 'title' | 'launcher';
/** Which background one of the player's own pictures is for: the game's menus, or the launcher. */
export type Place = 'title' | 'launcher';

export interface BottleColour {
  id: string;
  name: string;
  hex: string;
  /** From this month on. */
  months: number;
}

export interface PlusStatus {
  active: boolean;
  months: number;
  /** Unix milliseconds. */
  until: number | null;
  renews: boolean;
  waiting: boolean;
  colour: string;
  discord: boolean;
}

/** What the player can choose for a module that the AI made. */
export type ModuleOption = { id: string; name: string } & (
  | { type: 'color' | 'text'; start: string }
  | { type: 'number'; start: number; from: number; to: number; step?: number }
  | { type: 'switch'; start: boolean }
  | { type: 'choice'; start: string; choices: string[] }
);
export type ModuleValue = string | number | boolean;

export interface ModuleView {
  id: string;
  on: boolean;
  name: string;
  about: string;
  options: ModuleOption[];
  values: Record<string, ModuleValue>;
  /** What the player has asked for, the oldest first. */
  wishes: string[];
  /** What the AI said at last. */
  says: string;
  can_undo: boolean;
  /** It was made with Potent+, which the player doesn't have any more. */
  locked: boolean;
}

export interface ModulesView {
  modules: ModuleView[];
  /** Nothing until the server has said so. */
  allowance: { ready: boolean; left: number; most: number; plus: boolean } | null;
  version: number;
}

export type ModuleChange =
  | { do: 'switch'; on: boolean }
  | { do: 'set'; option: string; value: ModuleValue | null }
  | { do: 'undo' | 'delete' };

export interface PlusView {
  /** This launcher has a server. */
  available: boolean;
  offer: { price: string; on_sale: boolean; test: boolean; free: Perk[]; discord: boolean; invite: string | null } | null;
  colours: BottleColour[];
  me: string | null;
  member: boolean;
  colour: string | null;
  status: PlusStatus | null;
  perks: Perk[];
  /** When the player's own pictures were changed. */
  title: number | null;
  launcher: number | null;
  version: number;
}

export type PlusAction = { do: 'subscribe' | 'cancel' | 'link_discord' | 'unlink_discord' } | { do: 'colour'; colour: string };

export interface PlusDone {
  status: PlusStatus;
  /** A page that has to be opened. Only in the preview; the desktop app does it by itself. */
  open: string | null;
}

/** What a friend does right now. */
export type Presence = { state: 'offline' | 'online' } | { state: 'playing'; version: string };

export interface ChatMessage {
  id: number;
  from: string;
  to: string;
  text: string;
  /** Unix milliseconds. */
  at: number;
}

/** Somebody the player knows, or who wants to. `asked` by the player, `asking` the player. */
export interface Friend {
  id: string;
  name: string;
  relation: 'friend' | 'asked' | 'asking' | 'blocked';
  presence: Presence;
  last: ChatMessage | null;
  unread: number;
}

export interface FriendsView {
  state: 'unavailable' | 'off' | 'no_account' | 'connecting' | 'online' | 'offline';
  reason: string | null;
  /** Id of the account whose friends these are. */
  me: string | null;
  hidden: boolean;
  people: Friend[];
  version: number;
}

export interface Chat {
  messages: ChatMessage[];
  /** There is nothing older. */
  whole: boolean;
}

export type FriendAction =
  | { do: 'add'; name: string }
  | { do: 'accept' | 'remove' | 'block' | 'report' | 'unblock'; id: string }
  | { do: 'read'; with: string }
  | { do: 'hide'; hidden: boolean };

/** What the player chooses for an instance. Null is what the settings say. */
export interface Choices {
  name: string;
  version: string;
  loader: Loader;
  client_mod: boolean;
  memory_mb: number | null;
  window: Settings['display'] | null;
}

export interface Instance extends Choices {
  id: string;
  /** Its game folder. Instances from before there were any share one. */
  folder: string;
  created_at: number;
  last_played: number | null;
  seconds_played: number;
}

export type ContentKind = 'mod' | 'resource_pack' | 'shader';

/** Something the player has added to an instance. */
export interface ContentItem {
  kind: ContentKind;
  file: string;
  enabled: boolean;
  name: string;
  version: string | null;
  description: string | null;
  size_bytes: number;
  /** Where it is from, if it was added in Browse. */
  source: { project_id: string; version_id: string; version_number: string; title: string; icon_url: string | null } | null;
}

/** A newer version of something that is there. */
export interface ContentUpdate {
  kind: ContentKind;
  file: string;
  name: string;
  from: string;
  to: string;
}

export type ContentFix =
  | { kind: 'switch_on' | 'switch_off'; file: string; name: string }
  | { kind: 'install'; project: string; name: string }
  | { kind: 'search'; text: string };

/** Something that is wrong with the mods of an instance. */
export interface ContentProblem {
  /** `stops`: Fabric won't start the game like this. */
  level: 'stops' | 'careful' | 'info';
  text: string;
  files: string[];
  fixes: ContentFix[];
}

export type ModrinthSort = 'relevance' | 'downloads' | 'follows' | 'newest' | 'updated';

export interface ModrinthSearch {
  kind: ContentKind;
  text: string;
  version: string | null;
  category: string | null;
  sort: ModrinthSort;
  offset: number;
}

export interface ModrinthHit {
  project_id: string;
  slug: string | null;
  title: string;
  description: string;
  author: string;
  icon_url: string | null;
  downloads: number;
  follows: number;
  date_modified: string | null;
  display_categories: string[];
}

export interface ModrinthInstalled {
  title: string;
  version: string;
  /** Other mods that it needs and that came with it. */
  with: string[];
  unchanged: boolean;
}

export interface LogFile {
  name: string;
  size_bytes: number;
  modified_at: number;
}

export interface LogPart {
  text: string;
  next: number;
  skipped: boolean;
  more: boolean;
}

export interface Storage {
  game_files: number;
  java: number;
  instances: { folder: string; bytes: number }[];
  logs: number;
  cache: number;
  other: number;
  total: number;
}

export interface Issue {
  field: string;
  message: string;
}

export interface SettingsView {
  settings: Settings;
  notice: string | null;
  total_memory_mb: number | null;
  recommended_memory_mb: number;
  effective_memory_mb: number;
  recommended_jvm_args: string[];
}

export interface SettingsCheck {
  issues: Issue[];
  preset: Preset;
  effective_memory_mb: number;
}

export interface AppInfo {
  launcher_version: string;
  data_dir: string;
  /** The Potent Client mod in this launcher and the Minecraft versions it works in. */
  client_mod: { version: string; minecraft: string[] } | null;
  stage: number;
  /** Whether this build knows where newer ones are announced. */
  updates: boolean;
  /** Whether this build can show the game on Discord. */
  discord: boolean;
  /** The launcher had to stop itself the last time. */
  crashed_before: boolean;
  /** A developer build: Play starts Minecraft's free demo when nobody is signed in. */
  demo: boolean;
}

/** A newer launcher. */
export interface NewVersion {
  version: string;
  notes: string;
  size_bytes: number;
  package: 'portable' | 'deb' | 'setup';
}

export interface Licences {
  /** `texts` are places in the other list. */
  libraries: { name: string; version: string; licence: string; link: string; texts: number[] }[];
  texts: string[];
}

export interface Account {
  id: string;
  name: string;
  skin: { url: string; slim: boolean } | null;
  needs_sign_in: boolean;
}

/** Done in the running game: the list or the active account is another one now, or the player wants to add one. */
export type AccountEvent = 'changed' | 'sign_in_wanted';

export interface AccountsView {
  /** Id of the account that plays. */
  active: string | null;
  accounts: Account[];
  notice: string | null;
}

export interface Progress {
  files_done: number;
  files_total: number;
  bytes_done: number;
  bytes_total: number;
  bytes_per_second: number;
}

/** The Potent Client mod in the running game. */
export type ModStatus =
  | { state: 'starting' }
  | { state: 'ready'; ready_ms: number; graphics: string; device: string; renderer_problem: string | null }
  | { state: 'other_version'; version: string | null };

export type Activity =
  | { state: 'idle' }
  | { state: 'checking'; version: string }
  | ({ state: 'downloading'; version: string } & Progress)
  | { state: 'removing'; version: string }
  | {
      state: 'running';
      version: string;
      pid: number;
      started_at: number;
      closing: boolean;
      /** Null without the mod. */
      client_mod: ModStatus | null;
    };

export interface GameExit {
  version: string;
  crashed: boolean;
  code: number | null;
  seconds: number;
  log: string;
  crash_report: string | null;
  /** How far the mod had come. Null without it. */
  client_mod: ModStatus | null;
}

export interface GameStatus {
  activity: Activity;
  /** The id of the instance that this is about. Null if it is about a version. */
  instance: string | null;
  /** Why the last job failed. */
  error: string | null;
  /** What the last install, check or removal did. */
  report:
    | { job: 'installed'; version: string; files: number; added: number; repaired: number; downloaded_bytes: number }
    | { job: 'removed'; version: string; freed_bytes: number }
    | null;
  last_exit: GameExit | null;
}

export interface InstalledVersion {
  version: string;
  kind: VersionKind;
  fabric_loader: string | null;
  complete: boolean;
  installed_at: number;
  last_played: number | null;
  size_bytes: number;
  /** "component/version" of Mojang's Java, or null if another Java is used. */
  java_runtime: string | null;
}

export type Folder = 'data' | 'game' | 'mods' | 'resource_packs' | 'shaders' | 'game_logs';
export type GameFile = 'log' | 'crash_report';

export type Origin = { kind: 'network' } | { kind: 'cache'; stale: boolean; error: string | null };

export interface Fetched<T> {
  data: T;
  origin: Origin;
  fetched_at: number;
}

export type VersionKind = 'release' | 'snapshot' | 'old_beta' | 'old_alpha' | 'other';

export interface VersionEntry {
  id: string;
  kind: VersionKind;
  release_time: string;
  fabric: boolean | null;
  /** Whether this launcher installs it. */
  supported: boolean;
}

export interface VersionCatalog {
  latest_release: string;
  latest_snapshot: string;
  versions: VersionEntry[];
  fabric_loader: string | null;
  manifest_origin: Origin;
  manifest_fetched_at: number;
  fabric_error: string | null;
}

export interface VersionDetails {
  id: string;
  kind: VersionKind;
  release_time: string;
  java_major: number | null;
  java_component: string | null;
  sha1: string;
}

export interface NewsItem {
  id: string;
  title: string;
  tag: string | null;
  date: string;
  text: string;
  image_url: string | null;
  link: string | null;
}

export interface PatchNote {
  id: string;
  title: string;
  version: string;
  kind: string;
  date: string;
  summary: string;
  image_url: string | null;
  link: string | null;
}

export interface SystemInfo {
  os: string;
  os_version: string | null;
  kernel: string | null;
  arch: string;
  cpu: string;
  logical_cores: number;
  physical_cores: number | null;
  total_memory_mb: number;
  available_memory_mb: number;
}

export interface JavaInstall {
  path: string;
  version: string;
  major: number;
  vendor: string | null;
  arch: string | null;
  source: string;
}

export interface VulkanDevice {
  name: string;
  device_type: 'integrated' | 'discrete' | 'virtual' | 'cpu' | 'other';
  api_version: string;
  driver_name: string | null;
  driver_info: string | null;
  vendor_id: number;
  device_id: number;
  meets_minecraft_vulkan: boolean;
  missing: string[];
}

export interface GpuReport {
  vulkan: {
    available: boolean;
    instance_version: string | null;
    devices: VulkanDevice[];
    error: string | null;
  };
  requirements_from: string;
}

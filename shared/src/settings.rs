//! Launcher settings: the schema stored in `settings.json`, defaults, presets and validation.
//!
//! Every struct uses `#[serde(default)]`, so a file missing some fields still loads, and unknown
//! fields are ignored. Old and new launchers can read each other's files.

use serde::{Deserialize, Serialize};

/// Current schema version. Bump it when a change needs migration code, which is in the launcher.
///
/// 2: up to 1, the launcher showed "Potent" as chosen even for versions its mod isn't made for.
/// 3: up to 2, there was no picture behind the launcher. Everyone gets to see it once.
pub const SCHEMA_VERSION: u32 = 4;
/// Smallest Java heap the launcher allows, in MiB.
pub const MIN_MEMORY_MB: u32 = 1024;
/// Largest Java heap the launcher allows, in MiB.
pub const MAX_MEMORY_MB: u32 = 65536;
/// RAM kept free for the OS when checking a manual heap size, in MiB.
pub const OS_HEADROOM_MB: u64 = 1024;
/// Allowed frame-rate limits. Minecraft's own slider goes from 10 to 260, where 260 means unlimited.
/// Here, 0 means unlimited.
pub const FPS_LIMIT_RANGE: std::ops::RangeInclusive<u32> = 10..=260;
/// Allowed window sizes in pixels.
pub const WIDTH_RANGE: std::ops::RangeInclusive<u32> = 640..=16384;
pub const HEIGHT_RANGE: std::ops::RangeInclusive<u32> = 480..=16384;
/// Allowed numbers of kept logs and of downloads at the same time (besides 0, automatic).
pub const KEPT_LOGS_RANGE: std::ops::RangeInclusive<u32> = 1..=1000;
pub const PARALLEL_RANGE: std::ops::RangeInclusive<u32> = 1..=64;

/// Garbage-collector flags based on the official Minecraft launcher's defaults. Memory flags
/// (`-Xmx`, `-Xms`) are added separately from the memory settings.
pub const RECOMMENDED_JVM_ARGS: &[&str] = &[
    "-XX:+UnlockExperimentalVMOptions",
    "-XX:+UseG1GC",
    "-XX:G1NewSizePercent=20",
    "-XX:G1ReservePercent=20",
    "-XX:MaxGCPauseMillis=50",
    "-XX:G1HeapRegionSize=32M",
];

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct Settings {
    pub schema_version: u32,
    pub game: GameSettings,
    pub java: JavaSettings,
    pub memory: MemorySettings,
    pub display: DisplaySettings,
    pub graphics: GraphicsSettings,
    pub preset: Preset,
    pub launcher: LauncherSettings,
}

impl Default for Settings {
    fn default() -> Self {
        Self {
            schema_version: SCHEMA_VERSION,
            game: GameSettings::default(),
            java: JavaSettings::default(),
            memory: MemorySettings::default(),
            display: DisplaySettings::default(),
            graphics: GraphicsSettings::default(),
            preset: Preset::Balanced,
            launcher: LauncherSettings::default(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct GameSettings {
    /// Version, loader and mod belong to the instances now. These are what an older launcher was set to; the first
    /// instances are made from them. `None` means "latest release".
    pub version: Option<String>,
    pub loader: Loader,
    /// Play with the Potent Client mod, in the versions it supports. Only with Fabric.
    pub client_mod: bool,
    pub show_snapshots: bool,
}

impl Default for GameSettings {
    fn default() -> Self {
        Self { version: None, loader: Loader::Fabric, client_mod: true, show_snapshots: false }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum Loader {
    #[default]
    Fabric,
    Vanilla,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(default)]
pub struct JavaSettings {
    /// Path to a `java` executable. `None` means automatic: the right Mojang runtime is downloaded
    /// for each version (Stage 2).
    pub path: Option<String>,
    pub jvm_args_mode: JvmArgsMode,
    /// Used when `jvm_args_mode` is `Custom`. Space-separated.
    pub custom_jvm_args: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum JvmArgsMode {
    #[default]
    Recommended,
    Custom,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct MemorySettings {
    pub mode: MemoryMode,
    /// Maximum Java heap in MiB, used when `mode` is `Manual`.
    pub max_mb: u32,
}

impl Default for MemorySettings {
    fn default() -> Self {
        Self { mode: MemoryMode::Auto, max_mb: 4096 }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum MemoryMode {
    #[default]
    Auto,
    Manual,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct DisplaySettings {
    pub width: u32,
    pub height: u32,
    pub fullscreen: bool,
}

impl Default for DisplaySettings {
    fn default() -> Self {
        Self { width: 1280, height: 720, fullscreen: false }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct GraphicsSettings {
    pub backend: GraphicsBackend,
    /// The Potent Client mod leaves out what nobody can see when the world is drawn. Without that, everything is left to
    /// Minecraft.
    pub faster_world: bool,
    /// Frame-rate limit. 0 means unlimited.
    pub fps_limit: u32,
    pub vsync: bool,
}

impl Default for GraphicsSettings {
    fn default() -> Self {
        let (fps_limit, vsync) = Preset::Balanced.graphics().unwrap_or((0, true));
        Self { backend: GraphicsBackend::Auto, faster_world: true, fps_limit, vsync }
    }
}

/// How the launcher itself looks and behaves.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct LauncherSettings {
    pub on_game_start: OnGameStart,
    /// Bring the launcher back to the front when the game has ended.
    pub front_after_game: bool,
    pub quit_after_game: bool,
    /// Show the window with the game's log when the game starts.
    pub open_console: bool,
    pub close_console: bool,
    /// Ask before something is removed.
    pub confirm_actions: bool,
    pub background: Background,
    /// The background moves.
    pub motion: bool,
    /// How many of the game's logs are kept.
    pub kept_logs: u32,
    /// Files that are downloaded at the same time. 0 lets the launcher choose.
    pub parallel_downloads: u32,
    /// Ask for a newer launcher when it starts.
    pub look_for_updates: bool,
    /// Friends and chat. Off until the player wants it, because a server then knows about them.
    pub friends: bool,
    /// The Discord on this computer shows that Potent Client is played.
    pub discord: bool,
}

impl Default for LauncherSettings {
    fn default() -> Self {
        Self {
            on_game_start: OnGameStart::Keep,
            front_after_game: true,
            quit_after_game: false,
            open_console: true,
            close_console: false,
            confirm_actions: true,
            background: Background::End,
            motion: true,
            kept_logs: 10,
            parallel_downloads: 0,
            look_for_updates: true,
            friends: false,
            discord: true,
        }
    }
}

/// What the launcher's window does when the game starts.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum OnGameStart {
    #[default]
    Keep,
    Minimize,
    /// It comes back when the game ends.
    Hide,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum Background {
    /// Islands made of blocks in a dark purple sky.
    #[default]
    End,
    Cave,
    Hexagons,
    Mountains,
    Waves,
    Plain,
    /// A picture of the player's own. It comes with Potent+; without it, the launcher shows the End.
    Own,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum GraphicsBackend {
    /// Let Minecraft choose (its "Default" graphics API setting).
    #[default]
    Auto,
    /// Minecraft's own Vulkan backend (26.2 and newer).
    Vulkan,
    /// Minecraft's own OpenGL backend.
    Opengl,
    /// The renderer that comes with the Potent Client mod. Without the mod, or if it doesn't start, Minecraft
    /// chooses, as with `Auto`.
    PotentWgpu,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum Preset {
    /// VSync off, no frame-rate limit: lowest latency, highest power use, may tear.
    MaxFps,
    /// VSync on: no tearing and even frame pacing, capped at the display's refresh rate.
    #[default]
    Balanced,
    /// VSync on and a 60 FPS limit, for laptops on battery.
    BatterySaver,
    /// Values that don't match a preset.
    Custom,
}

impl Preset {
    pub const ALL: [Preset; 3] = [Preset::MaxFps, Preset::Balanced, Preset::BatterySaver];

    /// `(fps_limit, vsync)` for this preset. `None` for `Custom`.
    pub fn graphics(self) -> Option<(u32, bool)> {
        match self {
            Preset::MaxFps => Some((0, false)),
            Preset::Balanced => Some((0, true)),
            Preset::BatterySaver => Some((60, true)),
            Preset::Custom => None,
        }
    }
}

/// A problem found by [`Settings::validate`]. `field` is the dotted path of the setting.
#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct Issue {
    pub field: String,
    pub message: String,
}

/// Java heap size chosen automatically from the total RAM, in MiB. Kept modest on purpose: a larger
/// heap uses more memory without making a lightly modded game faster.
pub fn recommended_max_memory_mb(total_ram_mb: Option<u64>) -> u32 {
    let Some(total) = total_ram_mb else { return 2048 };
    let mb = match total {
        0..4096 => total / 2,
        4096..8192 => 2048,
        8192..16384 => 3072,
        _ => 4096,
    };
    mb.clamp(u64::from(MIN_MEMORY_MB), u64::from(MAX_MEMORY_MB)) as u32
}

impl Settings {
    /// Apply a preset's graphics values. `Custom` changes nothing but the label.
    pub fn apply_preset(&mut self, preset: Preset) {
        if let Some((fps_limit, vsync)) = preset.graphics() {
            self.graphics.fps_limit = fps_limit;
            self.graphics.vsync = vsync;
        }
        self.preset = preset;
    }

    /// The preset whose values equal the current graphics settings, or `Custom`.
    pub fn matching_preset(&self) -> Preset {
        let current = (self.graphics.fps_limit, self.graphics.vsync);
        Preset::ALL.into_iter().find(|p| p.graphics() == Some(current)).unwrap_or(Preset::Custom)
    }

    /// The heap size that will be used, in MiB.
    pub fn effective_max_memory_mb(&self, total_ram_mb: Option<u64>) -> u32 {
        match self.memory.mode {
            MemoryMode::Auto => recommended_max_memory_mb(total_ram_mb),
            MemoryMode::Manual => self.memory.max_mb,
        }
    }

    /// Check every setting. An empty list means the settings can be saved.
    pub fn validate(&self, total_ram_mb: Option<u64>) -> Vec<Issue> {
        let mut issues = Vec::new();
        let mut push = |field: &str, message: String| {
            issues.push(Issue { field: field.to_string(), message });
        };

        if self.memory.mode == MemoryMode::Manual {
            let mb = self.memory.max_mb;
            if mb < MIN_MEMORY_MB {
                push("memory.max_mb", format!("Use at least {MIN_MEMORY_MB} MiB."));
            } else if mb > MAX_MEMORY_MB {
                push("memory.max_mb", format!("Use at most {MAX_MEMORY_MB} MiB."));
            } else if let Some(total) = total_ram_mb
                && u64::from(mb) + OS_HEADROOM_MB > total
            {
                push(
                    "memory.max_mb",
                    format!(
                        "This computer has {total} MiB of RAM. Leave {OS_HEADROOM_MB} MiB for the \
                             system: use at most {} MiB.",
                        total.saturating_sub(OS_HEADROOM_MB)
                    ),
                );
            }
        }

        if !WIDTH_RANGE.contains(&self.display.width) {
            push(
                "display.width",
                format!("Width must be from {} to {} pixels.", WIDTH_RANGE.start(), WIDTH_RANGE.end()),
            );
        }
        if !HEIGHT_RANGE.contains(&self.display.height) {
            push(
                "display.height",
                format!("Height must be from {} to {} pixels.", HEIGHT_RANGE.start(), HEIGHT_RANGE.end()),
            );
        }

        let fps = self.graphics.fps_limit;
        if fps != 0 && !FPS_LIMIT_RANGE.contains(&fps) {
            push(
                "graphics.fps_limit",
                format!(
                    "Use 0 for unlimited, or a limit from {} to {}.",
                    FPS_LIMIT_RANGE.start(),
                    FPS_LIMIT_RANGE.end()
                ),
            );
        }

        if let Some(path) = &self.java.path
            && path.trim().is_empty()
        {
            push("java.path", "Choose a Java program, or switch back to automatic.".to_string());
        }
        if self.java.jvm_args_mode == JvmArgsMode::Custom {
            let args = &self.java.custom_jvm_args;
            if args.len() > 4096 {
                push("java.custom_jvm_args", "JVM arguments are limited to 4096 characters.".to_string());
            }
            if args.split_whitespace().any(|a| a.starts_with("-Xmx") || a.starts_with("-Xms")) {
                push("java.custom_jvm_args", "Set memory in the Memory section, not with -Xmx or -Xms.".to_string());
            }
        }

        if !KEPT_LOGS_RANGE.contains(&self.launcher.kept_logs) {
            push("launcher.kept_logs", "Keep from 1 to 1000 logs.".to_string());
        }
        let parallel = self.launcher.parallel_downloads;
        if parallel != 0 && !PARALLEL_RANGE.contains(&parallel) {
            push("launcher.parallel_downloads", "Use from 1 to 64 downloads at the same time.".to_string());
        }

        if let Some(version) = &self.game.version
            && (version.trim().is_empty() || version.len() > 64)
        {
            push("game.version", "Pick a version from the list.".to_string());
        }

        issues
    }
}

#[cfg(test)]
#[allow(clippy::field_reassign_with_default)] // Tests change one field at a time on purpose.
mod tests {
    use super::*;

    #[test]
    fn defaults_are_valid_and_round_trip() {
        let settings = Settings::default();
        assert!(settings.validate(Some(16 * 1024)).is_empty());
        let json = serde_json::to_string(&settings).unwrap();
        let back: Settings = serde_json::from_str(&json).unwrap();
        assert_eq!(settings, back);
    }

    #[test]
    fn missing_fields_take_defaults_and_unknown_fields_are_ignored() {
        let json = r#"{ "graphics": { "vsync": false }, "something_new": 42 }"#;
        let settings: Settings = serde_json::from_str(json).unwrap();
        assert!(!settings.graphics.vsync);
        assert_eq!(settings.graphics.fps_limit, 0);
        assert_eq!(settings.memory, MemorySettings::default());
        assert_eq!(settings.schema_version, SCHEMA_VERSION);
    }

    #[test]
    fn enums_use_snake_case() {
        let mut settings = Settings::default();
        settings.graphics.backend = GraphicsBackend::PotentWgpu;
        settings.preset = Preset::BatterySaver;
        let json = serde_json::to_string(&settings).unwrap();
        assert!(json.contains(r#""backend":"potent_wgpu""#));
        assert!(json.contains(r#""preset":"battery_saver""#));
    }

    #[test]
    fn recommended_memory_follows_total_ram() {
        assert_eq!(recommended_max_memory_mb(None), 2048);
        assert_eq!(recommended_max_memory_mb(Some(3000)), 1500);
        assert_eq!(recommended_max_memory_mb(Some(1500)), MIN_MEMORY_MB);
        assert_eq!(recommended_max_memory_mb(Some(6000)), 2048);
        assert_eq!(recommended_max_memory_mb(Some(12000)), 3072);
        assert_eq!(recommended_max_memory_mb(Some(23000)), 4096);
    }

    #[test]
    fn presets_apply_and_are_recognised() {
        let mut settings = Settings::default();
        settings.apply_preset(Preset::BatterySaver);
        assert_eq!((settings.graphics.fps_limit, settings.graphics.vsync), (60, true));
        assert_eq!(settings.matching_preset(), Preset::BatterySaver);
        settings.graphics.fps_limit = 144;
        assert_eq!(settings.matching_preset(), Preset::Custom);
        settings.apply_preset(Preset::MaxFps);
        assert_eq!(settings.matching_preset(), Preset::MaxFps);
    }

    #[test]
    fn validation_reports_each_problem() {
        let mut s = Settings::default();
        s.memory = MemorySettings { mode: MemoryMode::Manual, max_mb: 15_500 };
        s.display.width = 100;
        s.graphics.fps_limit = 5;
        s.java.path = Some("  ".into());
        s.java.jvm_args_mode = JvmArgsMode::Custom;
        s.java.custom_jvm_args = "-Xmx8G -XX:+UseZGC".into();
        let fields: Vec<String> = s.validate(Some(16_000)).into_iter().map(|i| i.field).collect();
        assert_eq!(
            fields,
            ["memory.max_mb", "display.width", "graphics.fps_limit", "java.path", "java.custom_jvm_args"]
        );
    }

    #[test]
    fn manual_memory_within_limits_is_accepted() {
        let mut s = Settings::default();
        s.memory = MemorySettings { mode: MemoryMode::Manual, max_mb: 8192 };
        assert!(s.validate(Some(16_000)).is_empty());
        assert_eq!(s.effective_max_memory_mb(Some(16_000)), 8192);
    }
}

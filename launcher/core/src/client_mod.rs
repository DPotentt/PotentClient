//! The Potent Client mod. The launcher carries it and adds it to the game.
//!
//! The two talk through two small files in the data folder: `launch.json`, written here, and
//! `answer.json`, written by the mod (the package `link` in `client/`). The tests of both sides use
//! the same samples, in `client/src/test/resources`.

use std::fmt;
use std::path::PathBuf;

use potent_shared::paths::DataDir;
use potent_shared::settings::{GraphicsBackend, Preset, Settings};
use serde::{Deserialize, Serialize};

use crate::account_line::Address;
use crate::error::{CoreError, Result};
use crate::fsutil;

// build.rs writes `BUNDLED`, the mods inside this launcher, those for the newest Minecraft last. Empty if there was none to put in.
include!(concat!(env!("OUT_DIR"), "/client_mod.rs"));

/// The video behind the game's menus. All versions of the mod play the same one, so it isn't in each of them.
const VIDEO: &[u8] = include_bytes!("../../../shared/media/title-screen.m1v");
const VIDEO_FILE: &str = "title-screen.m1v";

/// Raised, here and in the mod, when an older reader would misunderstand the files.
const FORMAT: u32 = 1;
const FILE_NAME: &str = "potent-client-";
/// The mod needs this Java. Minecraft 1.21.11 would come with Java 21, but runs with this one as well.
pub const JAVA: (&str, u32) = ("java-runtime-epsilon", 25);

/// A build of the mod.
#[derive(Clone, Copy)]
pub struct ClientMod {
    /// The launcher it belongs to and the Minecraft version it was built for, such as `0.1.0+26.4.1`.
    pub version: &'static str,
    /// The Minecraft versions it is for, the newest last.
    pub minecraft: &'static [&'static str],
    /// The oldest Fabric Loader it works with.
    pub fabric_loader: &'static str,
    pub jar: &'static [u8],
}

impl fmt::Debug for ClientMod {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "ClientMod({}, {} bytes)", self.version, self.jar.len())
    }
}

/// What the interface knows about the mod in the running game.
#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
#[serde(tag = "state", rename_all = "snake_case")]
pub enum ModStatus {
    /// The game is still loading.
    Starting,
    /// The game has loaded, and this launcher's mod with it.
    Ready {
        /// From the start of Java to the first screen.
        ready_ms: u64,
        /// What the game really draws with, such as `Vulkan`.
        graphics: String,
        device: String,
        /// Why the game doesn't draw with the Potent renderer, if that was chosen and didn't start.
        renderer_problem: Option<String>,
    },
    /// Another version of the mod runs, for example one from the mods folder.
    OtherVersion { version: Option<String> },
}

/// `launch.json`: written before the game starts, and again when settings change while it runs.
#[derive(Serialize)]
struct LaunchFile<'a> {
    format: u32,
    launcher_version: &'a str,
    mod_version: &'a str,
    settings: ModSettings,
    accounts: Option<LineToAccounts<'a>>,
}

/// Where the mod can ask about accounts (`account_line`).
#[derive(Serialize)]
struct LineToAccounts<'a> {
    port: u16,
    password: &'a str,
}

#[derive(Serialize)]
struct ModSettings {
    preset: Preset,
    fps_limit: u32,
    vsync: bool,
    fullscreen: bool,
    graphics: GraphicsBackend,
    memory_mb: u32,
}

/// `answer.json`: the mod writes it once the game shows its first screen.
#[derive(Deserialize)]
struct Answer {
    format: u32,
    mod_version: String,
    ready_ms: u64,
    graphics: String,
    device: String,
    renderer_problem: Option<String>,
}

fn answer_file(data: &DataDir) -> PathBuf {
    data.client_dir().join("answer.json")
}

/// The file through which the launcher talks to the mod.
pub fn launch_file(data: &DataDir) -> PathBuf {
    data.client_dir().join("launch.json")
}

impl ClientMod {
    pub fn supports(&self, minecraft: &str) -> bool {
        self.minecraft.contains(&minecraft)
    }

    /// Where the launcher keeps the mod. Not in the mods folder, which is the user's.
    pub fn jar_file(&self, data: &DataDir) -> PathBuf {
        data.client_dir().join(format!("{FILE_NAME}{}.jar", self.version))
    }

    /// Get everything ready for a game that is about to start with the mod.
    pub fn prepare(
        &self,
        settings: &Settings,
        memory_mb: u32,
        accounts: Option<&Address>,
        data: &DataDir,
    ) -> Result<()> {
        let jar = self.jar_file(data);
        if !std::fs::read(&jar).is_ok_and(|bytes| bytes == self.jar) {
            fsutil::write_atomic(&jar, self.jar).map_err(|e| CoreError::io(&jar, e))?;
            tracing::info!("the client mod {} is in place", self.version);
        }
        // The game is fine without it, so it isn't a reason not to start.
        let video = data.client_dir().join(VIDEO_FILE);
        if !std::fs::read(&video).is_ok_and(|bytes| bytes == VIDEO)
            && let Err(e) = fsutil::write_atomic(&video, VIDEO)
        {
            tracing::warn!("{} could not be written: {e}", video.display());
        }
        for entry in std::fs::read_dir(data.client_dir()).into_iter().flatten().flatten() {
            let name = entry.file_name().to_string_lossy().into_owned();
            if name.starts_with(FILE_NAME) && name.ends_with(".jar") && entry.path() != jar {
                tracing::info!("removing the older {name}");
                let _ = std::fs::remove_file(entry.path());
            }
        }
        // The last game's answer must not pass for this one's.
        let answer = answer_file(data);
        match std::fs::remove_file(&answer) {
            Err(e) if e.kind() != std::io::ErrorKind::NotFound => return Err(CoreError::io(&answer, e)),
            _ => {}
        }
        tell(self.version, settings, memory_mb, accounts, data)?;
        Ok(())
    }
}

/// Tell the mod the current settings, and where it can ask about accounts. `false` if it knows all that.
pub fn tell(
    mod_version: &str,
    settings: &Settings,
    memory_mb: u32,
    accounts: Option<&Address>,
    data: &DataDir,
) -> Result<bool> {
    let message = LaunchFile {
        format: FORMAT,
        launcher_version: potent_shared::VERSION,
        mod_version,
        settings: ModSettings {
            preset: settings.preset,
            fps_limit: settings.graphics.fps_limit,
            vsync: settings.graphics.vsync,
            fullscreen: settings.display.fullscreen,
            graphics: settings.graphics.backend,
            memory_mb,
        },
        accounts: accounts.map(|line| LineToAccounts { port: line.port, password: line.password.expose() }),
    };
    let json = serde_json::to_vec_pretty(&message)
        .map_err(|e| CoreError::Invalid(format!("The client mod can't be told the settings: {e}")))?;
    let path = launch_file(data);
    if std::fs::read(&path).is_ok_and(|known| known == json) {
        return Ok(false);
    }
    fsutil::write_private(&path, &json).map_err(|e| CoreError::io(&path, e))?;
    Ok(true)
}

/// What the mod has answered so far. `mod_version` is the one the game was started with.
pub async fn status(mod_version: &str, data: &DataDir) -> ModStatus {
    let answer = tokio::fs::read(answer_file(data)).await.ok();
    let Some(answer) = answer.and_then(|bytes| serde_json::from_slice::<serde_json::Value>(&bytes).ok()) else {
        return ModStatus::Starting;
    };
    let version = answer["mod_version"].as_str().map(str::to_string);
    match serde_json::from_value::<Answer>(answer) {
        Ok(Answer { format: FORMAT, mod_version: running, ready_ms, graphics, device, renderer_problem })
            if running == mod_version =>
        {
            ModStatus::Ready { ready_ms, graphics, device, renderer_problem }
        }
        _ => ModStatus::OtherVersion { version },
    }
}

#[cfg(test)]
mod tests {
    use std::cmp::Ordering;

    use super::*;
    use potent_shared::settings::MemoryMode;

    const TEST_MOD: ClientMod =
        ClientMod { version: "0.1.0+26.4.1", minecraft: &["26.4.1"], fabric_loader: "0.20.1", jar: b"the mod" };

    fn data() -> (tempfile::TempDir, DataDir) {
        let folder = tempfile::tempdir().unwrap();
        let data = DataDir::at(folder.path());
        (folder, data)
    }

    fn line() -> Address {
        Address { port: 40123, password: crate::auth::session::Secret::new("0f1e2d3c") }
    }

    fn settings() -> Settings {
        let mut settings = Settings::default();
        settings.graphics.fps_limit = 144;
        settings.graphics.backend = GraphicsBackend::Vulkan;
        settings.memory.mode = MemoryMode::Manual;
        settings.memory.max_mb = 4096;
        settings.preset = settings.matching_preset();
        settings
    }

    #[test]
    fn the_mod_understands_the_launcher() {
        let (_folder, data) = data();
        TEST_MOD.prepare(&settings(), 4096, Some(&line()), &data).unwrap();
        let written: serde_json::Value = serde_json::from_slice(&std::fs::read(launch_file(&data)).unwrap()).unwrap();
        let mut sample: serde_json::Value =
            serde_json::from_str(include_str!("../../../client/src/test/resources/launch.json")).unwrap();
        sample["launcher_version"] = potent_shared::VERSION.into();
        assert_eq!(written, sample);
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            let mode = launch_file(&data).metadata().unwrap().permissions().mode();
            assert_eq!(mode & 0o777, 0o600, "it has a password in it");
        }
    }

    #[tokio::test]
    async fn the_launcher_understands_the_mod() {
        let (_folder, data) = data();
        assert_eq!(status(TEST_MOD.version, &data).await, ModStatus::Starting);
        std::fs::create_dir_all(data.client_dir()).unwrap();
        let answer = |text: &str| std::fs::write(answer_file(&data), text).unwrap();
        let sample = include_str!("../../../client/src/test/resources/answer.json");
        answer(sample);
        let ready = |renderer_problem: Option<&str>| ModStatus::Ready {
            ready_ms: 8250,
            graphics: "Vulkan".to_string(),
            device: "Some \"GPU\"".to_string(),
            renderer_problem: renderer_problem.map(str::to_string),
        };
        assert_eq!(status(TEST_MOD.version, &data).await, ready(None));
        answer(include_str!("../../../client/src/test/resources/answer-fallback.json"));
        assert_eq!(status(TEST_MOD.version, &data).await, ready(Some("There is no graphics card with Vulkan")));

        let other = |version: Option<&str>| ModStatus::OtherVersion { version: version.map(str::to_string) };
        assert_eq!(status("0.2.0+26.4.1", &data).await, other(Some("0.1.0+26.4.1")));
        answer(r#"{ "format": 2, "mod_version": "0.9.0+27.1", "ready": 1 }"#);
        assert_eq!(status(TEST_MOD.version, &data).await, other(Some("0.9.0+27.1")));
        answer("{}");
        assert_eq!(status(TEST_MOD.version, &data).await, other(None));
        // Not written completely yet.
        answer(&sample[..sample.len() / 2]);
        assert_eq!(status(TEST_MOD.version, &data).await, ModStatus::Starting);
    }

    #[test]
    fn the_right_mod_is_in_place_before_every_start() {
        let (_folder, data) = data();
        let jar = TEST_MOD.jar_file(&data);
        TEST_MOD.prepare(&settings(), 4096, None, &data).unwrap();
        assert_eq!(std::fs::read(&jar).unwrap(), TEST_MOD.jar);

        std::fs::write(&jar, b"damaged").unwrap();
        std::fs::write(data.client_dir().join("potent-client-0.0.9+26.4.1.jar"), b"old").unwrap();
        std::fs::write(answer_file(&data), b"{}").unwrap();
        TEST_MOD.prepare(&settings(), 4096, None, &data).unwrap();
        assert_eq!(std::fs::read(&jar).unwrap(), TEST_MOD.jar);
        let mut left: Vec<_> = std::fs::read_dir(data.client_dir()).unwrap().flatten().map(|e| e.file_name()).collect();
        left.sort();
        assert_eq!(left, ["launch.json", "potent-client-0.1.0+26.4.1.jar", VIDEO_FILE], "nothing old");
        assert_eq!(std::fs::read(data.client_dir().join(VIDEO_FILE)).unwrap(), VIDEO);
    }

    #[test]
    fn only_news_is_told() {
        let (_folder, data) = data();
        let mut settings = settings();
        let tell = |settings: &Settings, memory_mb, line| {
            super::tell(TEST_MOD.version, settings, memory_mb, line, &data).unwrap()
        };
        assert!(tell(&settings, 4096, None));
        assert!(!tell(&settings, 4096, None));
        // Something the mod has no use for.
        settings.game.show_snapshots = true;
        assert!(!tell(&settings, 4096, None));
        assert!(tell(&settings, 6144, None));
        // A launcher that was opened again has another port.
        assert!(tell(&settings, 6144, Some(&line())));
    }

    /// Those in this build, if it has any.
    #[test]
    fn the_bundled_mods_belong_to_this_launcher() {
        let mut seen = Vec::new();
        for bundled in BUNDLED {
            assert!(bundled.version.starts_with(&format!("{}+", potent_shared::VERSION)), "{bundled:?}");
            let mut jar = zip::ZipArchive::new(std::io::Cursor::new(bundled.jar)).unwrap();
            let about: serde_json::Value = serde_json::from_reader(jar.by_name("fabric.mod.json").unwrap()).unwrap();
            assert_eq!(about["id"], "potent-client");
            assert_eq!(about["version"], bundled.version);
            assert_eq!(about["depends"]["minecraft"], serde_json::json!(bundled.minecraft));
            assert_eq!(about["depends"]["fabricloader"], format!(">={}", bundled.fabric_loader));
            assert_eq!(about["depends"]["java"], format!(">={}", JAVA.1));
            seen.extend(bundled.minecraft.iter().copied());
        }
        let mut sorted = seen.clone();
        sorted.sort_by(
            |one, other| if crate::versions::is_older(one, other) { Ordering::Less } else { Ordering::Greater },
        );
        assert_eq!(seen, sorted, "every version has one mod, and the newest comes last");
    }
}

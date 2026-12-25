//! Starting Minecraft: the command line, the settings that go into `options.txt`, and the process.

use std::collections::{BTreeMap, HashMap};
use std::fmt;
use std::path::{Path, PathBuf};
use std::process::Stdio;
use std::time::SystemTime;

use potent_shared::paths::DataDir;
use potent_shared::settings::{GraphicsBackend, JvmArgsMode, RECOMMENDED_JVM_ARGS, Settings};

use crate::auth::session::Session;
use crate::client_mod::{self, ClientMod};
use crate::error::{CoreError, Result};
use crate::fsutil;
use crate::install::ReadyGame;
use crate::options_txt;
use crate::rules::{Features, Platform};
use crate::version_json::Argument;
use crate::versions::folder_name;

/// In `options.txt`, 260 is the slider's "Unlimited" position.
const UNLIMITED_FPS: u32 = 260;
/// The options that the client mod changes in the running game.
const LIVE_OPTIONS: [&str; 3] = ["maxFps", "enableVsync", "fullscreen"];
const ADD_MODS: &str = "-Dfabric.addMods=";

/// Who is playing. There is deliberately no way to start the full game without a [`Session`].
#[derive(Debug, Clone)]
pub enum Player {
    /// A signed-in account that owns Minecraft.
    Account(Session),
    /// Mojang's own free demo, for testing in developer builds. The game limits it to a demo world
    /// and a set playing time.
    #[cfg(feature = "demo")]
    Demo,
}

impl Player {
    fn is_demo(&self) -> bool {
        match self {
            Self::Account(_) => false,
            #[cfg(feature = "demo")]
            Self::Demo => true,
        }
    }

    /// Values for the account placeholders. `None` leaves an argument out.
    fn values(&self) -> [(&'static str, Option<String>); 6] {
        let (name, id, token, xuid, kind) = match self {
            Self::Account(session) => (
                session.profile().name.as_str(),
                session.profile().id.as_str(),
                session.access_token().expose(),
                session.xuid(),
                "msa",
            ),
            // A name and no account. The id is the one Minecraft itself derives for "Player" when
            // there is no account behind the name.
            #[cfg(feature = "demo")]
            Self::Demo => ("Player", "a01e3843e5213998958af459800e4d11", "0", None, "legacy"),
        };
        [
            ("auth_player_name", Some(name.to_string())),
            ("auth_uuid", Some(id.to_string())),
            ("auth_access_token", Some(token.to_string())),
            ("auth_xuid", xuid.map(str::to_string)),
            ("user_type", Some(kind.to_string())),
            // The official launcher's own telemetry id.
            ("clientid", None),
        ]
    }
}

/// A finished command line. Its debug form hides the access token.
#[derive(Clone)]
pub struct CommandLine {
    pub program: PathBuf,
    pub args: Vec<String>,
    /// The folder the game runs in.
    pub folder: PathBuf,
    /// Folders that have to exist before the game starts.
    pub create: Vec<PathBuf>,
}

impl fmt::Debug for CommandLine {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{}", self.program.display())?;
        let mut hide = false;
        for arg in &self.args {
            write!(f, " {}", if hide { "[hidden]" } else { arg })?;
            hide = arg == "--accessToken";
        }
        Ok(())
    }
}

/// Replace `${name}` placeholders. `None` if one of them has no value.
fn fill(text: &str, values: &HashMap<&str, Option<String>>) -> Option<String> {
    let mut filled = String::with_capacity(text.len());
    let mut rest = text;
    while let Some(start) = rest.find("${") {
        let Some(length) = rest[start..].find('}') else { break };
        let name = &rest[start + 2..start + length];
        filled.push_str(&rest[..start]);
        filled.push_str(values.get(name)?.as_deref()?);
        rest = &rest[start + length + 1..];
    }
    filled.push_str(rest);
    Some(filled)
}

/// Pick the arguments that apply and fill in their placeholders. An option whose value isn't known
/// (such as `--clientId ${clientid}`) is left out together with its name.
fn fill_all(
    arguments: &[Argument],
    platform: &Platform,
    features: Features,
    values: &HashMap<&str, Option<String>>,
) -> Vec<String> {
    let mut filled: Vec<String> = Vec::new();
    for argument in arguments {
        for value in argument.values(platform, features) {
            match fill(value, values) {
                Some(value) => filled.push(value),
                None => {
                    tracing::debug!("leaving out {value}: no value for it");
                    if filled.last().is_some_and(|previous| previous.starts_with("--") && !previous.contains('=')) {
                        filled.pop();
                    }
                }
            }
        }
    }
    filled
}

/// Split custom JVM arguments at spaces. Double quotes keep a value with spaces together.
fn split_args(text: &str) -> Vec<String> {
    let mut args = Vec::new();
    let mut current = String::new();
    let (mut quoted, mut started) = (false, false);
    for c in text.chars() {
        match c {
            '"' => {
                quoted = !quoted;
                started = true;
            }
            c if c.is_whitespace() && !quoted => {
                if started {
                    args.push(std::mem::take(&mut current));
                    started = false;
                }
            }
            c => {
                current.push(c);
                started = true;
            }
        }
    }
    if started {
        args.push(current);
    }
    args
}

/// The garbage-collector and tuning flags: the user's own, or Mojang's recommendation for this
/// version, or the official launcher's older defaults when the version has none.
fn tuning_flags(game: &ReadyGame, settings: &Settings) -> Vec<String> {
    if settings.java.jvm_args_mode == JvmArgsMode::Custom {
        return split_args(&settings.java.custom_jvm_args);
    }
    let mut flags: Vec<String> = if game.resolved.recommended_jvm_args.is_empty() {
        RECOMMENDED_JVM_ARGS.iter().map(|flag| flag.to_string()).collect()
    } else {
        game.resolved.recommended_jvm_args.clone()
    };
    if game.java_is_custom {
        // The flags are meant for Mojang's Java. Another one may not know them all, and would
        // otherwise refuse to start.
        flags.insert(0, "-XX:+IgnoreUnrecognizedVMOptions".to_string());
    }
    flags
}

/// Build the command line for a version that is ready to start. `client_mod` is only used with Fabric.
pub fn command_line(
    game: &ReadyGame,
    player: &Player,
    settings: &Settings,
    memory_mb: u32,
    client_mod: Option<&ClientMod>,
    data: &DataDir,
    platform: &Platform,
) -> Result<CommandLine> {
    let resolved = &game.resolved;
    let natives = data.natives_dir().join(folder_name(&resolved.version));
    let separator = if platform.os == "windows" { ";" } else { ":" };
    let class_path: Vec<String> = resolved.class_path.iter().map(|f| f.path.display().to_string()).collect();
    if let Some(bad) = class_path.iter().find(|path| path.contains(separator)) {
        return Err(CoreError::Invalid(format!(
            "Java can't use a data folder with {separator:?} in its name: {bad}. Move it with POTENT_DATA_DIR."
        )));
    }

    let mut values: HashMap<&str, Option<String>> = HashMap::from([
        ("version_name", Some(resolved.profile_name.clone())),
        ("version_type", Some(resolved.kind.clone())),
        ("game_directory", Some(data.game_dir().display().to_string())),
        ("assets_root", Some(data.assets_dir().display().to_string())),
        ("assets_index_name", Some(resolved.asset_index.id.clone())),
        ("natives_directory", Some(natives.display().to_string())),
        ("library_directory", Some(data.libraries_dir().display().to_string())),
        ("classpath", Some(class_path.join(separator))),
        ("classpath_separator", Some(separator.to_string())),
        ("launcher_name", Some("PotentClient".to_string())),
        ("launcher_version", Some(potent_shared::VERSION.to_string())),
        ("resolution_width", Some(settings.display.width.to_string())),
        ("resolution_height", Some(settings.display.height.to_string())),
        ("user_properties", Some("{}".to_string())),
    ]);
    values.extend(player.values());

    let features = Features { demo: player.is_demo(), custom_resolution: true };
    let mut args = vec![format!("-Xmx{memory_mb}M")];
    args.extend(tuning_flags(game, settings));
    args.extend(fill_all(&resolved.jvm_args, platform, features, &values));
    let mut create = vec![data.game_dir(), natives.clone()];
    // The game unpacks native libraries into folders named by `-Dsomething=<natives>/...`.
    create.extend(
        args.iter()
            .filter_map(|arg| arg.strip_prefix("-D")?.split_once('=').map(|(_, path)| PathBuf::from(path)))
            .filter(|path| path.starts_with(&natives)),
    );
    args.extend(resolved.loader_jvm_args.iter().cloned());
    if game.fabric_loader.is_some() {
        let mods = data.mods_dir(&folder_name(&resolved.version));
        args.push(format!("-Dfabric.modsFolder={}", mods.display()));
        create.push(mods);
        if let Some(client_mod) = client_mod {
            // The user's own arguments may add mods too, and Java only looks at the last value.
            let own = args.iter().rev().find_map(|arg| arg.strip_prefix(ADD_MODS)).filter(|own| !own.is_empty());
            let own = own.map(|own| format!("{own}{separator}")).unwrap_or_default();
            args.push(format!("{ADD_MODS}{own}{}", client_mod.jar_file(data).display()));
            args.push(format!("-Dpotent.launch={}", client_mod::launch_file(data).display()));
            if settings.graphics.backend == GraphicsBackend::PotentWgpu {
                args.push("-Dpotent.renderer=wgpu".to_string());
            }
            if !settings.graphics.faster_world {
                args.push("-Dpotent.improvements=vanilla".to_string());
            }
        }
    }
    args.push(resolved.main_class.clone());
    args.extend(fill_all(&resolved.game_args, platform, features, &values));
    args.extend(resolved.loader_game_args.iter().cloned());
    // The version file lists `--demo` under a rule. If a version ever left it out, starting without
    // it would start the full game, so make sure.
    if player.is_demo() && !args.iter().any(|arg| arg == "--demo") {
        args.push("--demo".to_string());
    }
    Ok(CommandLine { program: game.java.clone(), args, folder: data.game_dir(), create })
}

/// The launcher settings that Minecraft reads from `options.txt`.
fn options(settings: &Settings) -> Vec<(&'static str, String)> {
    let graphics = &settings.graphics;
    let fps = if graphics.fps_limit == 0 { UNLIMITED_FPS } else { graphics.fps_limit };
    let mut options = vec![
        ("maxFps", fps.to_string()),
        ("enableVsync", graphics.vsync.to_string()),
        ("fullscreen", settings.display.fullscreen.to_string()),
    ];
    let backend = match graphics.backend {
        // The Potent renderer comes with the client mod. What stands here is for games without the mod, and for
        // computers where that renderer doesn't start.
        GraphicsBackend::Auto | GraphicsBackend::PotentWgpu => "default",
        GraphicsBackend::Vulkan => "vulkan",
        GraphicsBackend::Opengl => "opengl",
    };
    options.push(("preferredGraphicsBackend", format!("\"{backend}\"")));
    options
}

/// The launcher's values that the game has got, so that only later changes are written.
fn applied_options_file(data: &DataDir) -> PathBuf {
    data.game_dir().join("launcher-options.json")
}

fn applied_options(data: &DataDir) -> BTreeMap<String, String> {
    let saved = std::fs::read(applied_options_file(data)).ok();
    saved.and_then(|bytes| serde_json::from_slice(&bytes).ok()).unwrap_or_default()
}

fn save_applied_options(applied: &BTreeMap<String, String>, data: &DataDir) -> Result<()> {
    let path = applied_options_file(data);
    let json = serde_json::to_vec_pretty(applied)
        .map_err(|e| CoreError::Invalid(format!("Could not save the applied options: {e}")))?;
    fsutil::write_atomic(&path, &json).map_err(|e| CoreError::io(&path, e))
}

/// Note that the client mod has changed these settings in the running game. The next start then
/// leaves them alone, and with them whatever the player changes in the game meanwhile.
pub fn options_changed_live(settings: &Settings, data: &DataDir) -> Result<()> {
    let mut applied = applied_options(data);
    let live = options(settings).into_iter().filter(|(key, _)| LIVE_OPTIONS.contains(key));
    applied.extend(live.map(|(key, value)| (key.to_string(), value)));
    save_applied_options(&applied, data)
}

/// Write the settings the game reads from its own file. A value is written only when it was changed
/// in the launcher since the last start, so what a player changes inside the game stays.
pub fn write_options(game: &ReadyGame, settings: &Settings, data: &DataDir) -> Result<()> {
    let path = data.game_dir().join("options.txt");
    let first_start = !path.exists();
    let client_jar = game.resolved.class_path.last().map(|jar| jar.path.as_path());
    let data_version = if first_start { client_jar.and_then(options_txt::data_version) } else { None };
    if first_start && data_version.is_none() {
        tracing::warn!("this version doesn't say its data version; the launcher's graphics settings apply next time");
        return Ok(());
    }

    let mut applied = if first_start { BTreeMap::new() } else { applied_options(data) };
    let mut changes = options(settings);
    changes.retain(|(key, value)| applied.get(*key) != Some(value));
    if changes.is_empty() {
        return Ok(());
    }
    options_txt::update(&path, &changes, data_version)?;
    applied.extend(changes.into_iter().map(|(key, value)| (key.to_string(), value)));
    save_applied_options(&applied, data)
}

/// Linux's C library gives nearly every thread its own pool of memory, up to eight pools for each processor, and what a
/// thread frees stays in its pool. Minecraft has many threads that need much memory for a moment, so hundreds of
/// megabytes lay around unused. `benchmarks/results/2026-12-24-memory.md` has the numbers.
const MEMORY_POOLS: (&str, &str) = ("MALLOC_ARENA_MAX", "2");

/// A started game.
#[derive(Debug)]
pub struct RunningGame {
    pub process: tokio::process::Child,
    pub pid: u32,
    pub log: PathBuf,
    pub started: SystemTime,
}

/// Start the game. It is independent of the launcher: closing the launcher doesn't close it.
/// `kept_logs` is the number of logs that are there afterwards, at most.
pub fn start(command: &CommandLine, kept_logs: u32, data: &DataDir) -> Result<RunningGame> {
    for folder in &command.create {
        std::fs::create_dir_all(folder).map_err(|e| CoreError::io(folder, e))?;
    }
    let logs = data.game_logs_dir();
    std::fs::create_dir_all(&logs).map_err(|e| CoreError::io(&logs, e))?;
    remove_old_logs(&logs, kept_logs as usize);
    let started = SystemTime::now();
    let log = logs.join(format!("{}.log", utc_file_name(started)));
    // The game writes to the file itself. Through a pipe, a launcher that hangs or is closed could
    // block the game or lose its output.
    let output = std::fs::File::create(&log).map_err(|e| CoreError::io(&log, e))?;
    let errors = output.try_clone().map_err(|e| CoreError::io(&log, e))?;

    tracing::debug!("starting {command:?}");
    let mut process = tokio::process::Command::new(&command.program);
    process
        .args(&command.args)
        .current_dir(&command.folder)
        .stdin(Stdio::null())
        .stdout(output)
        .stderr(errors)
        .kill_on_drop(false);
    // Java adds the contents of these to every command line. Settings meant for other programs have
    // broken many games; the launcher has its own setting for JVM arguments.
    for name in ["JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS"] {
        if std::env::var_os(name).is_some() {
            tracing::info!("not passing {name} on to the game");
            process.env_remove(name);
        }
    }
    if cfg!(target_os = "linux") && std::env::var_os(MEMORY_POOLS.0).is_none() {
        process.env(MEMORY_POOLS.0, MEMORY_POOLS.1);
    }
    // Its own process group, so Ctrl+C in a terminal that runs the launcher doesn't stop the game.
    #[cfg(unix)]
    process.process_group(0);
    let process = process
        .spawn()
        .map_err(|e| CoreError::Invalid(format!("Java could not be started ({}): {e}", command.program.display())))?;
    let pid = process.id().unwrap_or(0);
    Ok(RunningGame { process, pid, log, started })
}

/// Ask the game to close. It saves the open world first. `false` if it has already ended.
pub fn ask_to_close(pid: u32) -> bool {
    end(pid, false)
}

/// End the game at once. What it hasn't saved is lost. `false` if it has already ended.
pub fn end_by_force(pid: u32) -> bool {
    end(pid, true)
}

fn end(pid: u32, force: bool) -> bool {
    #[cfg(unix)]
    {
        use rustix::process::{Pid, Signal, kill_process};
        let signal = if force { Signal::KILL } else { Signal::TERM };
        let pid = i32::try_from(pid).ok().and_then(Pid::from_raw);
        pid.is_some_and(|pid| kill_process(pid, signal).is_ok())
    }
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        let mut taskkill = std::process::Command::new("taskkill");
        taskkill.args(["/PID", &pid.to_string()]).creation_flags(CREATE_NO_WINDOW);
        // Without /F it closes the game's window, as clicking its X would.
        if force {
            taskkill.arg("/F");
        }
        taskkill.status().is_ok_and(|status| status.success())
    }
}

/// The file that explains a crash: Minecraft's crash report, or Java's own.
pub fn crash_report(game_dir: &Path, pid: u32, since: SystemTime) -> Option<PathBuf> {
    let java_crash = game_dir.join(format!("hs_err_pid{pid}.log"));
    if java_crash.is_file() {
        return Some(java_crash);
    }
    std::fs::read_dir(game_dir.join("crash-reports"))
        .into_iter()
        .flatten()
        .flatten()
        .filter_map(|entry| Some((entry.metadata().ok()?.modified().ok()?, entry.path())))
        .filter(|(modified, path)| *modified >= since && path.extension().is_some_and(|e| e == "txt"))
        .max()
        .map(|(_, path)| path)
}

fn remove_old_logs(folder: &Path, kept: usize) {
    let mut logs: Vec<PathBuf> = std::fs::read_dir(folder)
        .into_iter()
        .flatten()
        .flatten()
        .map(|entry| entry.path())
        .filter(|path| path.extension().is_some_and(|e| e == "log"))
        .collect();
    // Names start with the date, so the oldest sort first.
    logs.sort();
    let extra = logs.len().saturating_sub(kept.saturating_sub(1));
    for log in &logs[..extra] {
        let _ = std::fs::remove_file(log);
    }
}

/// `2026-12-22_21-05-09`, in UTC.
fn utc_file_name(time: SystemTime) -> String {
    let seconds = time.duration_since(SystemTime::UNIX_EPOCH).map_or(0, |d| d.as_secs());
    let (days, second) = (seconds / 86_400, seconds % 86_400);
    // Days to a calendar date (Howard Hinnant's `civil_from_days`), for dates after 1970.
    let z = days + 719_468;
    let era = z / 146_097;
    let day_of_era = z % 146_097;
    let year_of_era = (day_of_era - day_of_era / 1460 + day_of_era / 36_524 - day_of_era / 146_096) / 365;
    let day_of_year = day_of_era - (365 * year_of_era + year_of_era / 4 - year_of_era / 100);
    let shifted_month = (5 * day_of_year + 2) / 153;
    let day = day_of_year - (153 * shifted_month + 2) / 5 + 1;
    let month = if shifted_month < 10 { shifted_month + 3 } else { shifted_month - 9 };
    let year = year_of_era + era * 400 + u64::from(month <= 2);
    format!("{year:04}-{month:02}-{day:02}_{:02}-{:02}-{:02}", second / 3600, second / 60 % 60, second % 60)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::downloads::Outcome;
    use crate::rules::tests::platform;
    use crate::version_json::tests::{VERSION, fabric_profile};
    use crate::version_json::{VersionFile, resolve};
    use potent_shared::settings::Preset;
    use std::time::Duration;

    fn ready(with_fabric: bool) -> ReadyGame {
        let file: VersionFile = serde_json::from_str(VERSION).unwrap();
        let profile = with_fabric.then(fabric_profile);
        let platform = platform("linux", "x86_64", None);
        ReadyGame {
            resolved: resolve(&file, profile.as_ref(), &DataDir::at("/data"), &platform).unwrap(),
            java: PathBuf::from("/data/runtimes/java-runtime-epsilon/25/bin/java"),
            java_is_custom: false,
            fabric_loader: with_fabric.then(|| "0.20.1".to_string()),
            outcome: Outcome::default(),
        }
    }

    const CLIENT_MOD: ClientMod =
        ClientMod { version: "0.1.0+26.4.1", minecraft: &["26.4.1"], fabric_loader: "0.20.1", jar: b"" };

    fn line(game: &ReadyGame, player: &Player, settings: &Settings) -> CommandLine {
        let platform = platform("linux", "x86_64", None);
        let mut command = command_line(game, player, settings, 4096, None, &DataDir::at("/data"), &platform).unwrap();
        same_slashes(&mut command);
        command
    }

    /// The tests run on Windows as well.
    fn same_slashes(command: &mut CommandLine) {
        for arg in &mut command.args {
            *arg = arg.replace('\\', "/");
        }
    }

    fn account() -> Player {
        Player::Account(Session::for_tests("very-secret-token"))
    }

    /// The value after an option.
    fn option<'a>(command: &'a CommandLine, name: &str) -> Option<&'a str> {
        let at = command.args.iter().position(|arg| arg == name)?;
        command.args.get(at + 1).map(String::as_str)
    }

    #[test]
    fn a_signed_in_player_gets_the_full_game() {
        let command = line(&ready(false), &account(), &Settings::default());
        assert_eq!(command.args[0], "-Xmx4096M");
        assert_eq!(option(&command, "--username"), Some("TestPlayer"));
        assert_eq!(option(&command, "--uuid"), Some("0123456789abcdef0123456789abcdef"));
        assert_eq!(option(&command, "--accessToken"), Some("very-secret-token"));
        assert_eq!(option(&command, "--xuid"), Some("2533274790000000"));
        assert_eq!(option(&command, "--version"), Some("26.4.1"));
        assert_eq!(option(&command, "--gameDir"), Some("/data/instances/default"));
        assert_eq!(option(&command, "--assetIndex"), Some("36"));
        assert_eq!((option(&command, "--width"), option(&command, "--height")), (Some("1280"), Some("720")));
        assert!(!command.args.iter().any(|arg| arg == "--demo"));
        // Mojang's recommended flags, from the version file.
        assert!(command.args.contains(&"-XX:+UseZGC".to_string()));
        // Quick play isn't offered, and the launcher has no value for the telemetry id.
        assert!(!command.args.iter().any(|arg| arg.starts_with("--quickPlay") || arg == "--clientId"));
        assert!(!command.args.iter().any(|arg| arg.contains("${")), "{command:?}");
        let main = command.args.iter().position(|arg| arg == "net.minecraft.client.main.Main").unwrap();
        assert!(command.args[..main].iter().all(|arg| !arg.starts_with("--username")));
        let class_path = option(&command, "-cp").unwrap();
        assert!(class_path.ends_with(":/data/versions/26.4.1/26.4.1.jar"), "{class_path}");
    }

    #[test]
    fn the_token_is_hidden_when_the_command_is_logged() {
        let command = line(&ready(false), &account(), &Settings::default());
        let logged = format!("{command:?}");
        assert!(logged.contains("--accessToken [hidden]") && !logged.contains("very-secret-token"), "{logged}");
    }

    #[test]
    fn native_library_folders_are_created() {
        let command = line(&ready(false), &account(), &Settings::default());
        for name in ["java", "jna", "lwjgl", "netty"] {
            assert!(command.create.contains(&PathBuf::from("/data/natives/26.4.1").join(name)), "{name}");
        }
    }

    #[test]
    fn fabric_starts_through_its_own_class_with_its_own_mods() {
        let command = line(&ready(true), &account(), &Settings::default());
        assert!(command.args.contains(&"net.fabricmc.loader.impl.launch.knot.KnotClient".to_string()));
        assert!(!command.args.contains(&"net.minecraft.client.main.Main".to_string()));
        // Fabric's value has spaces at both ends; it must arrive unchanged as one argument.
        assert!(command.args.contains(&"-DFabricMcEmu= net.minecraft.client.main.Main ".to_string()));
        assert!(command.args.contains(&"-Dfabric.modsFolder=/data/instances/default/mods/26.4.1".to_string()));
        assert_eq!(option(&command, "--version"), Some("fabric-loader-0.20.1-26.4.1"));
    }

    #[test]
    fn the_client_mod_joins_the_users_own_mods() {
        let mut settings = Settings::default();
        let with_mod = |game: &ReadyGame, settings: &Settings, os: &'static str| {
            let platform = platform(os, "x86_64", None);
            let data = DataDir::at("/data");
            let mut command =
                command_line(game, &account(), settings, 4096, Some(&CLIENT_MOD), &data, &platform).unwrap();
            same_slashes(&mut command);
            let mut args = command.args.into_iter().filter(|arg| arg.contains("addMods") || arg.contains("potent"));
            // Java looks at the last value.
            (args.clone().rfind(|arg| arg.contains("addMods")), args.find(|arg| arg.contains("launch=")))
        };
        let jar = "/data/client/potent-client-0.1.0+26.4.1.jar";
        let (mods, launch) = with_mod(&ready(true), &settings, "linux");
        assert_eq!(mods, Some(format!("-Dfabric.addMods={jar}")));
        assert_eq!(launch.as_deref(), Some("-Dpotent.launch=/data/client/launch.json"));

        settings.java.jvm_args_mode = JvmArgsMode::Custom;
        settings.java.custom_jvm_args = "-Dfabric.addMods=/my/mods".to_string();
        assert_eq!(with_mod(&ready(true), &settings, "linux").0, Some(format!("-Dfabric.addMods=/my/mods:{jar}")));
        assert_eq!(with_mod(&ready(true), &settings, "windows").0, Some(format!("-Dfabric.addMods=/my/mods;{jar}")));

        settings.java.custom_jvm_args = String::new();
        assert_eq!(with_mod(&ready(false), &settings, "linux"), (None, None), "it needs Fabric");
    }

    #[test]
    fn the_client_mod_brings_the_potent_renderer() {
        let chosen = |backend, client_mod| {
            let mut settings = Settings::default();
            settings.graphics.backend = backend;
            let (data, platform) = (DataDir::at("/data"), platform("linux", "x86_64", None));
            let command =
                command_line(&ready(true), &account(), &settings, 4096, client_mod, &data, &platform).unwrap();
            command.args.contains(&"-Dpotent.renderer=wgpu".to_string())
        };
        assert!(chosen(GraphicsBackend::PotentWgpu, Some(&CLIENT_MOD)));
        assert!(!chosen(GraphicsBackend::PotentWgpu, None), "nobody would listen");
        assert!(!chosen(GraphicsBackend::Vulkan, Some(&CLIENT_MOD)), "it wasn't chosen");
    }

    #[test]
    fn the_world_can_be_left_to_minecraft() {
        let is_left = |faster_world| {
            let mut settings = Settings::default();
            settings.graphics.faster_world = faster_world;
            let (data, platform) = (DataDir::at("/data"), platform("linux", "x86_64", None));
            let command =
                command_line(&ready(true), &account(), &settings, 4096, Some(&CLIENT_MOD), &data, &platform).unwrap();
            command.args.contains(&"-Dpotent.improvements=vanilla".to_string())
        };
        assert!(is_left(false));
        assert!(!is_left(true) && !is_left(Settings::default().graphics.faster_world), "that isn't the usual way");
    }

    #[cfg(feature = "demo")]
    #[test]
    fn the_demo_always_says_so() {
        let mut game = ready(false);
        assert!(line(&game, &Player::Demo, &Settings::default()).args.contains(&"--demo".to_string()));
        // Even if the version file didn't mention it.
        game.resolved.game_args.retain(|arg| !matches!(arg, Argument::Conditional { .. }));
        let command = line(&game, &Player::Demo, &Settings::default());
        assert_eq!(command.args.iter().filter(|arg| *arg == "--demo").count(), 1);
        assert_eq!(option(&command, "--accessToken"), Some("0"));
        assert_eq!(option(&command, "--xuid"), None);
    }

    #[test]
    fn custom_flags_replace_the_recommended_ones() {
        let mut settings = Settings::default();
        settings.java.jvm_args_mode = JvmArgsMode::Custom;
        settings.java.custom_jvm_args = "-XX:+UseSerialGC  -Dname=\"two words\"".to_string();
        let command = line(&ready(false), &account(), &settings);
        assert_eq!(command.args[1..3], ["-XX:+UseSerialGC", "-Dname=two words"]);
        assert!(!command.args.contains(&"-XX:+UseZGC".to_string()));
    }

    #[test]
    fn older_versions_and_other_javas_get_suitable_flags() {
        let mut game = ready(false);
        game.resolved.recommended_jvm_args.clear();
        assert!(line(&game, &account(), &Settings::default()).args.contains(&"-XX:+UseG1GC".to_string()));
        game.java_is_custom = true;
        let command = line(&game, &account(), &Settings::default());
        assert_eq!(command.args[1], "-XX:+IgnoreUnrecognizedVMOptions");
    }

    #[test]
    fn a_class_path_that_java_would_misread_is_refused() {
        let mut game = ready(false);
        game.resolved.class_path[0].path = PathBuf::from("/da:ta/lib.jar");
        let platform = platform("linux", "x86_64", None);
        let data = DataDir::at("/da:ta");
        let result = command_line(&game, &account(), &Settings::default(), 4096, None, &data, &platform);
        assert!(result.is_err());
    }

    #[test]
    fn launcher_settings_become_game_options() {
        let mut settings = Settings::default();
        settings.apply_preset(Preset::BatterySaver);
        settings.graphics.backend = GraphicsBackend::Opengl;
        assert_eq!(
            options(&settings),
            [
                ("maxFps", "60".to_string()),
                ("enableVsync", "true".to_string()),
                ("fullscreen", "false".to_string()),
                ("preferredGraphicsBackend", "\"opengl\"".to_string()),
            ]
        );
        settings.apply_preset(Preset::MaxFps);
        assert_eq!(options(&settings)[0], ("maxFps", "260".to_string()));
    }

    #[test]
    fn settings_changed_in_the_game_stay() {
        use std::io::Write;
        let dir = tempfile::tempdir().unwrap();
        let data = DataDir::at(dir.path());
        let mut game = ready(false);
        let jar_path = dir.path().join("client.jar");
        let mut jar = zip::ZipWriter::new(std::fs::File::create(&jar_path).unwrap());
        jar.start_file("version.json", zip::write::SimpleFileOptions::default()).unwrap();
        jar.write_all(br#"{ "world_version": 5141 }"#).unwrap();
        jar.finish().unwrap();
        game.resolved.class_path.last_mut().unwrap().path = jar_path;

        let path = data.game_dir().join("options.txt");
        let read = || std::fs::read_to_string(&path).unwrap();
        let mut settings = Settings::default();
        write_options(&game, &settings, &data).unwrap();
        assert!(read().starts_with("version:5141\n") && read().contains("enableVsync:true"), "{}", read());

        // The player turns VSync off in the game, then starts it again.
        std::fs::write(&path, read().replace("enableVsync:true", "enableVsync:false")).unwrap();
        write_options(&game, &settings, &data).unwrap();
        assert!(read().contains("enableVsync:false"));

        // Then sets a frame limit in the launcher: only that changes.
        settings.graphics.fps_limit = 120;
        write_options(&game, &settings, &data).unwrap();
        assert!(read().contains("enableVsync:false") && read().contains("maxFps:120"), "{}", read());

        // The mod changes settings in the running game, which saves them itself. Then the player
        // changes one of them again.
        settings.graphics.fps_limit = 200;
        settings.graphics.backend = GraphicsBackend::Opengl;
        options_changed_live(&settings, &data).unwrap();
        std::fs::write(&path, read().replace("maxFps:120", "maxFps:90")).unwrap();
        write_options(&game, &settings, &data).unwrap();
        assert!(read().contains("maxFps:90"), "{}", read());
        assert!(read().contains("preferredGraphicsBackend:\"opengl\""), "that one waits for a start: {}", read());
        settings.graphics.fps_limit = 120;

        // A deleted options file starts again from the launcher's settings.
        std::fs::remove_file(&path).unwrap();
        write_options(&game, &settings, &data).unwrap();
        assert!(read().contains("enableVsync:true") && read().contains("maxFps:120"), "{}", read());
    }

    #[cfg(target_os = "linux")]
    #[tokio::test]
    async fn the_game_shares_few_memory_pools() {
        let dir = tempfile::tempdir().unwrap();
        // Prints its environment, instead of a game.
        let command =
            CommandLine { program: "/usr/bin/env".into(), args: vec![], folder: dir.path().into(), create: vec![] };
        let mut game = start(&command, 10, &DataDir::at(dir.path())).unwrap();
        assert!(game.process.wait().await.unwrap().success());
        let printed = std::fs::read_to_string(&game.log).unwrap();
        let expected = std::env::var(MEMORY_POOLS.0).unwrap_or(MEMORY_POOLS.1.to_string());
        assert!(printed.lines().any(|line| line == format!("{}={expected}", MEMORY_POOLS.0)), "{printed}");
    }

    #[test]
    fn log_names_are_dates() {
        let at = |seconds| utc_file_name(SystemTime::UNIX_EPOCH + Duration::from_secs(seconds));
        assert_eq!(at(0), "1970-01-01_00-00-00");
        assert_eq!(at(951_782_399), "2000-02-28_23-59-59");
        assert_eq!(at(951_782_400), "2000-02-29_00-00-00");
        assert_eq!(at(1_798_066_800), "2026-12-23_23-00-00");
    }

    #[test]
    fn finds_the_newest_crash_report_of_this_run() {
        let dir = tempfile::tempdir().unwrap();
        let reports = dir.path().join("crash-reports");
        std::fs::create_dir_all(&reports).unwrap();
        std::fs::write(reports.join("crash-now-client.txt"), b"x").unwrap();
        let hour = Duration::from_secs(3600);
        let found = |since| crash_report(dir.path(), 42, since);
        assert!(found(SystemTime::now() - hour).unwrap().ends_with("crash-now-client.txt"));
        assert_eq!(found(SystemTime::now() + hour), None, "an old report doesn't explain a new crash");
        std::fs::write(dir.path().join("hs_err_pid42.log"), b"x").unwrap();
        assert!(found(SystemTime::now()).unwrap().ends_with("hs_err_pid42.log"));
    }

    #[test]
    fn only_recent_logs_are_kept() {
        let dir = tempfile::tempdir().unwrap();
        for day in 1..=15 {
            std::fs::write(dir.path().join(format!("2026-12-{day:02}_10-00-00.log")), b"x").unwrap();
        }
        remove_old_logs(dir.path(), 10);
        let mut left: Vec<_> = std::fs::read_dir(dir.path()).unwrap().flatten().map(|e| e.file_name()).collect();
        left.sort();
        assert_eq!(left.len(), 10 - 1, "one place is for the new log");
        assert_eq!(left[0], "2026-12-07_10-00-00.log");
    }
}

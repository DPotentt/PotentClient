use std::os::unix::fs::PermissionsExt;
use std::path::Path;
use std::time::Duration;

use potent_fake_services::{NEWEST, Person};
use potent_launcher_core::Launcher;
use potent_launcher_core::game::{Activity, GameExit};
use potent_shared::settings::JvmArgsMode;

use crate::{Computer, Usual, finished, wait_for};

/// Wait until the pretend game has started and noted how. Returns the process id.
pub async fn running(launcher: &Launcher) -> u32 {
    let status = wait_for(launcher, |status| {
        assert_ne!(status.activity, Activity::Idle, "{:?}", status.error);
        matches!(status.activity, Activity::Running { .. })
    });
    let Activity::Running { pid, .. } = status.await.activity else { unreachable!() };
    // The script notes its arguments and then sets up how it reacts to being closed.
    let log = launcher.data_dir().game_dir().join("started-with.txt");
    for _ in 0..200 {
        if std::fs::read_to_string(&log).is_ok_and(|text| text.contains("--height")) {
            tokio::time::sleep(Duration::from_millis(100)).await;
            return pid;
        }
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    panic!("the pretend game did not start");
}

/// The arguments the game was started with.
pub fn arguments(computer: &Computer) -> Vec<String> {
    let text = std::fs::read_to_string(computer.data.game_dir().join("started-with.txt")).unwrap();
    text.lines().map(str::to_string).collect()
}

/// Let the pretend game end by itself.
pub async fn end_with(computer: &Computer, launcher: &Launcher, code: &str) -> GameExit {
    std::fs::write(computer.data.game_dir().join("end-with.txt"), code).unwrap();
    let status = finished(launcher).await;
    assert_eq!(status.error, None);
    status.last_exit.expect("the game ran")
}

fn alive(pid: u32) -> bool {
    Path::new(&format!("/proc/{pid}/cmdline")).exists()
        && !std::fs::read(format!("/proc/{pid}/cmdline")).unwrap_or_default().is_empty()
}

#[tokio::test]
async fn an_owner_plays_the_full_game() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    launcher.play().await.unwrap();
    running(&launcher).await;

    let arguments = arguments(&computer);
    let after = |name: &str| arguments.iter().skip_while(|arg| *arg != name).nth(1).cloned();
    assert_eq!(after("--username").as_deref(), Some("AlexTester"));
    assert_eq!(after("--uuid").as_deref(), Some("11111111111141118111111111111111"));
    assert_eq!(after("--version").as_deref(), Some("fabric-loader-0.20.1-26.4.1"));
    let token = after("--accessToken").unwrap();
    assert!(computer.services.secrets().contains(&token), "the token Minecraft handed out");
    assert!(!arguments.contains(&"--demo".to_string()));
    assert!(arguments.contains(&"net.fabricmc.loader.impl.launch.knot.KnotClient".to_string()));

    let error = launcher.play().await.unwrap_err().to_string();
    assert_eq!(error, "Minecraft is running. Close it first.");
    let exit = end_with(&computer, &launcher, "0").await;
    assert!(!exit.crashed);
    assert_eq!(exit.code, Some(0));
    assert!(std::fs::read_to_string(&exit.log).unwrap().contains("The pretend game has started"));
    assert!(launcher.installed_versions().await.unwrap()[0].last_played.is_some());
}

#[tokio::test]
async fn settings_reach_the_game() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    let mut settings = launcher.settings().await.settings;
    settings.memory.mode = potent_shared::settings::MemoryMode::Manual;
    settings.memory.max_mb = 1536;
    settings.display.width = 1600;
    settings.graphics.fps_limit = 144;
    settings.java.jvm_args_mode = JvmArgsMode::Custom;
    settings.java.custom_jvm_args = "-Dmy.setting=\"with a space\"".to_string();
    launcher.save_settings(settings).await.unwrap();
    launcher.play().await.unwrap();
    running(&launcher).await;
    let arguments = arguments(&computer);
    assert_eq!(arguments[..2], ["-Xmx1536M", "-Dmy.setting=with a space"]);
    assert!(arguments.windows(2).any(|pair| pair == ["--width", "1600"]));
    let options = std::fs::read_to_string(computer.data.game_dir().join("options.txt")).unwrap();
    assert!(options.starts_with("version:5141\n") && options.contains("maxFps:144\n"), "{options}");
    end_with(&computer, &launcher, "0").await;
}

#[tokio::test]
async fn a_crash_is_reported_with_its_report() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    launcher.play().await.unwrap();
    running(&launcher).await;
    let reports = computer.data.game_dir().join("crash-reports");
    std::fs::create_dir_all(&reports).unwrap();
    std::fs::write(reports.join("crash-2026-client.txt"), b"// Oops.").unwrap();
    let exit = end_with(&computer, &launcher, "1").await;
    assert!(exit.crashed);
    assert_eq!(exit.code, Some(1));
    assert!(exit.crash_report.unwrap().ends_with("crash-2026-client.txt"));

    // A start leaves no report about files, only how the game ended.
    assert_eq!(launcher.game_status().report, None);
    launcher.dismiss_game_message();
    assert_eq!(launcher.game_status().last_exit, None);
}

#[tokio::test]
async fn closing_the_game_lets_it_save_and_force_does_not() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    let saved = computer.data.game_dir().join("saved.txt");
    launcher.play().await.unwrap();
    running(&launcher).await;
    launcher.stop_game(false);
    let closing = |activity: &Activity| matches!(activity, Activity::Running { closing: true, .. });
    assert!(closing(&launcher.game_status().activity) || launcher.game_status().activity == Activity::Idle);
    let exit = finished(&launcher).await.last_exit.unwrap();
    assert!(!exit.crashed, "the user closed it: {exit:?}");
    assert!(saved.exists());

    std::fs::remove_file(&saved).unwrap();
    std::fs::remove_file(computer.data.game_dir().join("started-with.txt")).unwrap();
    launcher.play().await.unwrap();
    let pid = running(&launcher).await;
    launcher.stop_game(true);
    let exit = finished(&launcher).await.last_exit.unwrap();
    assert!(!exit.crashed && !saved.exists());
    assert!(!alive(pid));
}

/// Start the game with a launcher that is closed right afterwards. Returns the game's process id.
pub fn play_and_close_the_launcher(computer: &Computer) -> u32 {
    let runtime = tokio::runtime::Runtime::new().unwrap();
    let pid = runtime.block_on(async {
        let launcher = computer.signed_in().await;
        launcher.play().await.unwrap();
        running(&launcher).await
    });
    runtime.shutdown_timeout(Duration::from_millis(200));
    pid
}

/// The game must not end, or notice anything, when the launcher is closed.
#[test]
fn the_game_outlives_the_launcher() {
    let computer = Computer::new();
    let pid = play_and_close_the_launcher(&computer);
    std::thread::sleep(Duration::from_millis(300));
    assert!(alive(pid));
    std::fs::write(computer.data.game_dir().join("end-with.txt"), "0").unwrap();
    for _ in 0..100 {
        if !alive(pid) {
            break;
        }
        std::thread::sleep(Duration::from_millis(20));
    }
    assert!(!alive(pid), "the pretend game did not end by itself");

    // Nobody was there to see it end. The next launcher isn't misled by what is left.
    assert!(computer.data.running_game_file().exists());
    let launcher = computer.launcher();
    launcher.find_running_game();
    assert_eq!(launcher.game_status().activity, Activity::Idle);
    assert!(!computer.data.running_game_file().exists());
}

#[test]
fn a_reopened_launcher_finds_the_running_game() {
    let computer = Computer::new();
    let pid = play_and_close_the_launcher(&computer);
    tokio::runtime::Runtime::new().unwrap().block_on(async {
        let launcher = computer.launcher();
        launcher.find_running_game();
        let Activity::Running { version, pid: found, closing, .. } = launcher.game_status().activity else {
            panic!("{:?}", launcher.game_status());
        };
        assert_eq!((version.as_str(), found, closing), (NEWEST, pid, false));

        launcher.stop_game(false);
        let exit = finished(&launcher).await.last_exit.unwrap();
        assert!(!exit.crashed, "the user closed it: {exit:?}");
        assert!(!alive(pid) && computer.data.game_dir().join("saved.txt").exists());
        assert!(std::fs::read_to_string(&exit.log).unwrap().contains("Saving worlds"));
        // From now on everything is as usual.
        assert!(!computer.data.running_game_file().exists());
        launcher.repair_version(NEWEST.to_string()).await.unwrap();
        assert_eq!(finished(&launcher).await.error, None);
    });
}

/// Also if it was open all the time, and the game was started by another one.
#[test]
fn no_launcher_changes_files_under_a_running_game() {
    let computer = Computer::new();
    let pid = play_and_close_the_launcher(&computer);
    tokio::runtime::Runtime::new().unwrap().block_on(async {
        let refused = |result: potent_launcher_core::Result<()>| {
            assert_eq!(result.unwrap_err().to_string(), "Minecraft is running. Close it first.");
        };
        refused(computer.launcher().remove_version(NEWEST.to_string()));
        refused(computer.launcher().repair_version(NEWEST.to_string()).await);
        let launcher = computer.launcher();
        refused(launcher.play().await);
        assert!(matches!(launcher.game_status().activity, Activity::Running { pid: found, .. } if found == pid));

        // Only its report can tell this launcher that the game crashed.
        let reports = computer.data.game_dir().join("crash-reports");
        std::fs::create_dir_all(&reports).unwrap();
        std::fs::write(reports.join("crash-2026-client.txt"), b"// Oops.").unwrap();
        let exit = end_with(&computer, &launcher, "1").await;
        assert!(exit.crashed && exit.code.is_none(), "{exit:?}");
        assert!(exit.crash_report.unwrap().ends_with("crash-2026-client.txt"));

        std::fs::remove_file(computer.data.game_dir().join("end-with.txt")).unwrap();
        std::fs::remove_file(computer.data.game_dir().join("started-with.txt")).unwrap();
        launcher.play().await.unwrap();
        let pid = running(&launcher).await;
        let second = computer.launcher();
        second.find_running_game();
        second.stop_game(true);
        assert!(!finished(&second).await.last_exit.unwrap().crashed);
        assert!(!alive(pid));
        // The launcher that started it sees that it was killed, but not by whom.
        assert_eq!(finished(&launcher).await.last_exit.unwrap().code, None);
    });
}

#[tokio::test]
async fn a_cancelled_start_never_starts_the_game() {
    let computer = Computer::with_big_files(2_000_000);
    let launcher = computer.signed_in().await;
    computer.services.set_pace(Some(1_000_000));
    launcher.play().await.unwrap();
    wait_for(&launcher, |status| matches!(status.activity, Activity::Downloading { .. })).await;
    launcher.cancel_install();
    let status = finished(&launcher).await;
    assert_eq!((status.error, status.report, status.last_exit), (None, None, None));
    assert!(!computer.data.game_dir().join("started-with.txt").exists());
}

/// Ownership is checked again for every new session, not only when signing in.
#[tokio::test]
async fn losing_the_game_or_the_connection_means_no_full_game() {
    let computer = Computer::new();
    computer.sign_in(&computer.launcher(), Person::GamePass).await.unwrap();
    computer.services.set_game_pass(false);
    let launcher = computer.launcher();
    launcher.play().await.unwrap();
    let error = finished(&launcher).await.error.unwrap();
    assert!(error.contains("doesn't own Minecraft: Java Edition"), "{error}");

    computer.services.stop();
    launcher.play().await.unwrap();
    assert!(finished(&launcher).await.error.unwrap().contains("Could not reach"));
    assert!(!computer.data.game_dir().join("started-with.txt").exists());
}

#[tokio::test]
async fn a_chosen_java_has_to_be_new_enough() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    let java = computer.data.root().join("my-java");
    let choose = async |version: &str| {
        // Answers the launcher's question about its version; otherwise behaves like the pretend game.
        let script = format!(
            "#!/bin/sh\ncase \"$*\" in *-XshowSettings*) printf '    java.version = {version}\\n    java.vendor = Me\\n    \
             os.arch = amd64\\n' >&2; exit 0;; esac\nprintf '%s\\n' \"$0\" \"$@\" > started-with.txt\nsleep 0.2\n"
        );
        std::fs::write(&java, script).unwrap();
        std::fs::set_permissions(&java, std::fs::Permissions::from_mode(0o755)).unwrap();
        let mut settings = launcher.settings().await.settings;
        settings.java.path = Some(java.display().to_string());
        launcher.save_settings(settings).await.unwrap();
        launcher.play().await.unwrap();
        finished(&launcher).await
    };
    let error = choose("21.0.2").await.error.unwrap();
    assert!(error.contains("needs Java 25") && error.contains("is version 21"), "{error}");

    let status = choose("25.0.1").await;
    assert_eq!(status.error, None);
    let arguments = arguments(&computer);
    assert_eq!(arguments[0], java.display().to_string());
    assert!(arguments.contains(&"-XX:+IgnoreUnrecognizedVMOptions".to_string()));
    let record = launcher.installed_versions().await.unwrap().remove(0);
    assert_eq!((record.version.as_str(), record.java_runtime), (NEWEST, None));
    assert!(!computer.data.runtimes_dir().exists(), "no need to download one");
}

#[cfg(feature = "demo")]
#[tokio::test]
async fn a_developer_build_plays_the_demo_without_an_account() {
    let computer = Computer::new();
    let launcher = computer.launcher();
    assert!(launcher.app_info().demo);
    launcher.play().await.unwrap();
    running(&launcher).await;
    assert!(arguments(&computer).contains(&"--demo".to_string()));
    assert!(!computer.services.take_requests().iter().any(|path| path.contains("microsoft") || path.contains("xbox")));
    end_with(&computer, &launcher, "0").await;
}

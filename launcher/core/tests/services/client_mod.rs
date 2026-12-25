//! Playing with the client mod. [`CLIENT_MOD`] stands in for the real one.

use std::path::Path;
use std::time::Duration;

use potent_fake_services::{FABRIC, NEWEST, OLDEST};
use potent_launcher_core::Launcher;
use potent_launcher_core::client_mod::{ClientMod, ModStatus};
use potent_launcher_core::game::{Activity, GameStatus};
use potent_shared::settings::{Loader, MemoryMode, Settings};
use serde_json::{Value, json};

use crate::account_line::{ASK_ACCOUNTS, ask};
use crate::play::{arguments, end_with, play_and_close_the_launcher, running};
use crate::{CLIENT_MOD, Computer, Usual, finished, wait_for};

fn mod_status(status: &GameStatus) -> Option<ModStatus> {
    match &status.activity {
        Activity::Running { client_mod, .. } => client_mod.clone(),
        activity => panic!("the game isn't running: {activity:?}"),
    }
}

/// Let the mod answer, and wait until the launcher has understood it.
async fn mod_says(computer: &Computer, launcher: &Launcher, version: &str) -> ModStatus {
    let answer = json!({
        "format": 1, "mod_version": version, "ready_ms": 8250, "graphics": "Vulkan", "device": "Some GPU"
    });
    // In one step: the mod takes the file as soon as it sees it.
    let game = computer.data.game_dir();
    std::fs::write(game.join("answer.tmp"), answer.to_string()).unwrap();
    std::fs::rename(game.join("answer.tmp"), game.join("mod-says.json")).unwrap();
    let status = wait_for(launcher, |status| mod_status(status) != Some(ModStatus::Starting)).await;
    mod_status(&status).unwrap()
}

fn ready() -> ModStatus {
    ModStatus::Ready {
        ready_ms: 8250,
        graphics: "Vulkan".to_string(),
        device: "Some GPU".to_string(),
        renderer_problem: None,
    }
}

fn read_json(path: &Path) -> Value {
    serde_json::from_slice(&std::fs::read(path).unwrap()).unwrap()
}

/// What the launcher tells the mod.
fn told(computer: &Computer) -> Value {
    read_json(&computer.data.client_dir().join("launch.json"))
}

/// Wait until the mod is told something else than `before`.
async fn told_next(computer: &Computer, before: &Value) -> Value {
    for _ in 0..200 {
        let now = told(computer);
        if now != *before {
            return now;
        }
        tokio::time::sleep(Duration::from_millis(10)).await;
    }
    panic!("the mod was told nothing new");
}

async fn change(launcher: &Launcher, change: impl FnOnce(&mut Settings)) {
    let mut settings = launcher.settings().await.settings;
    change(&mut settings);
    launcher.save_settings(settings).await.unwrap();
}

#[tokio::test]
async fn the_mod_comes_along_and_answers() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    // Left behind by the last game.
    let old_answer = computer.data.client_dir().join("answer.json");
    std::fs::create_dir_all(computer.data.client_dir()).unwrap();
    std::fs::write(&old_answer, json!({ "format": 1, "mod_version": CLIENT_MOD.version }).to_string()).unwrap();
    change(&launcher, |settings| settings.graphics.fps_limit = 144).await;

    launcher.play().await.unwrap();
    running(&launcher).await;
    assert!(!old_answer.exists());
    assert_eq!(mod_status(&launcher.game_status()), Some(ModStatus::Starting));

    let jar = computer.data.client_dir().join("potent-client-0.1.0+26.4.1.jar");
    assert_eq!(std::fs::read(&jar).unwrap(), CLIENT_MOD.jar);
    let arguments = arguments(&computer);
    assert!(arguments.contains(&format!("-Dfabric.addMods={}", jar.display())), "{arguments:?}");
    // The user's own mods are elsewhere, and theirs alone.
    let mods = computer.data.mods_dir(NEWEST);
    assert!(arguments.contains(&format!("-Dfabric.modsFolder={}", mods.display())));
    assert_eq!(std::fs::read_dir(mods).unwrap().count(), 0);
    let told = told(&computer);
    assert_eq!((&told["mod_version"], &told["settings"]["fps_limit"]), (&json!(CLIENT_MOD.version), &json!(144)));

    assert_eq!(mod_says(&computer, &launcher, CLIENT_MOD.version).await, ready());
    assert_eq!(end_with(&computer, &launcher, "0").await.client_mod, Some(ready()));

    // The answer belongs to that game, not to the next one.
    launcher.play().await.unwrap();
    std::fs::remove_file(computer.data.game_dir().join("end-with.txt")).unwrap();
    running(&launcher).await;
    assert_eq!(mod_status(&launcher.game_status()), Some(ModStatus::Starting));
    assert_eq!(end_with(&computer, &launcher, "1").await.client_mod, Some(ModStatus::Starting), "it never got ready");
}

#[tokio::test]
async fn new_settings_reach_the_running_game() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    launcher.play().await.unwrap();
    running(&launcher).await;
    let first = told(&computer);
    let options = computer.data.game_dir().join("options.txt");
    let options_before = std::fs::read_to_string(&options).unwrap();
    let applied = || read_json(&computer.data.game_dir().join("launcher-options.json"));

    // While the game loads, the mod isn't listening yet.
    change(&launcher, |settings| settings.graphics.fps_limit = 75).await;
    tokio::time::sleep(Duration::from_millis(400)).await;
    assert_eq!(told(&computer), first);
    mod_says(&computer, &launcher, CLIENT_MOD.version).await;
    let second = told_next(&computer, &first).await;
    assert_eq!(second["settings"]["fps_limit"], 75);

    change(&launcher, |settings| {
        settings.display.fullscreen = true;
        settings.memory.mode = MemoryMode::Manual;
        settings.memory.max_mb = 1536;
    })
    .await;
    let third = told_next(&computer, &second).await;
    assert_eq!((&third["settings"]["fullscreen"], &third["settings"]["memory_mb"]), (&json!(true), &json!(1536)));

    // The game saves its options itself. The launcher only remembers that it has them.
    for _ in 0..100 {
        if applied()["fullscreen"] == "true" {
            break;
        }
        tokio::time::sleep(Duration::from_millis(10)).await;
    }
    assert_eq!((&applied()["maxFps"], &applied()["fullscreen"]), (&json!("75"), &json!("true")));
    assert_eq!(std::fs::read_to_string(&options).unwrap(), options_before);
    end_with(&computer, &launcher, "0").await;
}

/// A second launcher window, or one that was closed and opened again.
#[test]
fn a_launcher_that_did_not_start_the_game_talks_to_the_mod_too() {
    let computer = Computer::new();
    let watching = computer.launcher();
    play_and_close_the_launcher(&computer);
    tokio::runtime::Runtime::new().unwrap().block_on(async {
        // It was open all the time and hasn't noticed the game. Saving settings makes it look.
        assert_eq!(watching.game_status().activity, Activity::Idle);
        let first = told(&computer);
        change(&watching, |settings| settings.graphics.vsync = false).await;
        assert_eq!(mod_status(&watching.game_status()), Some(ModStatus::Starting));
        assert_eq!(mod_says(&computer, &watching, CLIENT_MOD.version).await, ready());
        let now = told_next(&computer, &first).await;
        assert_eq!(now["settings"]["vsync"], false);
        // The game asks this launcher about accounts from now on: the one that started it is closed.
        assert_ne!(now["accounts"]["password"], first["accounts"]["password"]);

        let reopened = computer.launcher();
        reopened.find_running_game();
        let status = wait_for(&reopened, |status| mod_status(status) != Some(ModStatus::Starting)).await;
        assert_eq!(mod_status(&status), Some(ready()));
        told_next(&computer, &now).await;
        assert_eq!(ask(&computer, ASK_ACCOUNTS).await["accounts"][0]["name"], "AlexTester");
        assert_eq!(end_with(&computer, &reopened, "0").await.client_mod, Some(ready()));
    });
}

#[tokio::test]
async fn another_version_of_the_mod_is_noticed() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    launcher.play().await.unwrap();
    running(&launcher).await;
    let first = told(&computer);
    let other = ModStatus::OtherVersion { version: Some("0.0.9+26.4.1".to_string()) };
    assert_eq!(mod_says(&computer, &launcher, "0.0.9+26.4.1").await, other);
    // Nobody knows whether it would understand.
    change(&launcher, |settings| settings.graphics.fps_limit = 75).await;
    tokio::time::sleep(Duration::from_millis(400)).await;
    assert_eq!(told(&computer), first);
    end_with(&computer, &launcher, "0").await;
}

#[tokio::test]
async fn plain_fabric_vanilla_and_other_versions_go_without() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    let play = async |loader: Loader, client_mod: bool, version: &str| {
        change(&launcher, |settings| {
            settings.game.loader = loader;
            settings.game.client_mod = client_mod;
            settings.game.version = Some(version.to_string());
        })
        .await;
        let _ = std::fs::remove_file(computer.data.game_dir().join("end-with.txt"));
        let _ = std::fs::remove_file(computer.data.game_dir().join("started-with.txt"));
        launcher.play().await.unwrap();
        running(&launcher).await;
        assert_eq!(mod_status(&launcher.game_status()), None);
        let arguments = arguments(&computer);
        assert!(!arguments.iter().any(|arg| arg.contains("addMods") || arg.contains("potent.launch")));
        assert_eq!(end_with(&computer, &launcher, "0").await.client_mod, None);
        arguments.iter().any(|arg| arg.contains("fabric"))
    };
    assert!(play(Loader::Fabric, false, NEWEST).await);
    assert!(play(Loader::Fabric, true, OLDEST).await, "the mod isn't for this version, Fabric is");
    assert!(!play(Loader::Vanilla, true, NEWEST).await);
    assert!(!computer.data.client_dir().exists());
}

/// The one for the oldest version needs a newer Java than the game itself.
#[tokio::test]
async fn every_version_gets_its_own_mod() {
    const OLD_MOD: ClientMod = ClientMod { version: "0.1.0+1.21.11", minecraft: &[OLDEST], ..CLIENT_MOD };
    let computer = Computer::new();
    computer.signed_in().await;
    let launcher = computer.launcher_with(&[OLD_MOD, CLIENT_MOD]);
    let versions = launcher.app_info().client_mod.unwrap().minecraft;
    assert_eq!(versions, [OLDEST, NEWEST], "the interface takes the newest from the end");

    let play = async |version: &str, client_mod: bool| {
        change(&launcher, |settings| {
            settings.game.version = Some(version.to_string());
            settings.game.client_mod = client_mod;
        })
        .await;
        let _ = std::fs::remove_file(computer.data.game_dir().join("end-with.txt"));
        let _ = std::fs::remove_file(computer.data.game_dir().join("started-with.txt"));
        launcher.play().await.unwrap();
        running(&launcher).await;
        let arguments = arguments(&computer);
        end_with(&computer, &launcher, "0").await;
        let java = std::fs::read_to_string(computer.data.game_dir().join("started-by.txt")).unwrap();
        let runtime = java.split('/').find(|part| part.starts_with("java-runtime-")).unwrap().to_string();
        let added = arguments.iter().find_map(|argument| argument.strip_prefix("-Dfabric.addMods="));
        (runtime, added.map(|file| file.rsplit('/').next().unwrap().to_string()))
    };
    let (epsilon, delta) = ("java-runtime-epsilon".to_string(), "java-runtime-delta".to_string());
    assert_eq!(play(OLDEST, true).await, (epsilon.clone(), Some("potent-client-0.1.0+1.21.11.jar".to_string())));
    assert_eq!(play(NEWEST, true).await, (epsilon, Some("potent-client-0.1.0+26.4.1.jar".to_string())));
    assert_eq!(play(OLDEST, false).await, (delta, None), "without the mod, it is as Mojang made it");
}

/// Fabric refuses to start with a mod that needs a newer loader.
#[tokio::test]
async fn fabric_is_updated_if_the_mod_needs_it() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    launcher.install_version(NEWEST.to_string()).await.unwrap();
    assert_eq!(finished(&launcher).await.error, None);

    // As if it had been installed when 0.19.2 was the newest.
    let file = computer.data.versions_dir().join(NEWEST).join("install.json");
    let record = std::fs::read_to_string(&file).unwrap();
    std::fs::write(&file, record.replace(FABRIC, "0.19.2")).unwrap();
    assert_eq!(launcher.installed_versions().await.unwrap()[0].fabric_loader.as_deref(), Some("0.19.2"));

    launcher.play().await.unwrap();
    running(&launcher).await;
    assert!(arguments(&computer).contains(&format!("fabric-loader-{FABRIC}-{NEWEST}")));
    assert_eq!(launcher.installed_versions().await.unwrap()[0].fabric_loader.as_deref(), Some(FABRIC));
    end_with(&computer, &launcher, "0").await;
}

/// What the launcher did up to its settings' version 1: it said "Potent", and started Fabric alone.
#[tokio::test]
async fn an_old_choice_without_the_mod_is_changed_once() {
    let computer = Computer::new();
    let file = computer.data.settings_file();
    std::fs::create_dir_all(file.parent().unwrap()).unwrap();
    let old = format!(r#"{{ "schema_version": 1, "game": {{ "version": "{OLDEST}", "loader": "fabric" }} }}"#);
    std::fs::write(&file, old).unwrap();

    let launcher = computer.signed_in().await;
    let view = launcher.settings().await;
    assert_eq!(view.settings.game.version.as_deref(), Some(NEWEST));
    assert!(view.notice.unwrap().contains(NEWEST));
    launcher.play().await.unwrap();
    running(&launcher).await;
    assert_eq!(mod_says(&computer, &launcher, CLIENT_MOD.version).await, ready());
    end_with(&computer, &launcher, "0").await;

    // Going back is the player's choice, and it lasts.
    change(&launcher, |settings| settings.game.version = Some(OLDEST.to_string())).await;
    let reopened = computer.launcher().settings().await;
    assert_eq!(reopened.settings.game.version.as_deref(), Some(OLDEST));
    assert_eq!(reopened.notice, None);
}

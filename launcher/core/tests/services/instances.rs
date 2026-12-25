//! Instances, and what the player adds to them from Modrinth.

use std::path::PathBuf;

use potent_fake_services::{Fault, NEWEST, OLDEST, TOO_OLD};
use potent_launcher_core::content::Kind;
use potent_launcher_core::instances::Choices;
use potent_launcher_core::modrinth::{Search, Sort};
use potent_launcher_core::{Folder, Launcher};
use potent_shared::settings::Loader;

use crate::Computer;

fn choices(name: &str, version: &str) -> Choices {
    let (name, version) = (name.to_string(), version.to_string());
    Choices { name, version, loader: Loader::Fabric, client_mod: true, memory_mb: None, window: None }
}

#[cfg(unix)]
fn find(launcher: &Launcher, id: &str) -> potent_launcher_core::instances::Instance {
    launcher.instances().into_iter().find(|instance| instance.id == id).unwrap()
}

fn files(launcher: &Launcher, id: &str, folder: Folder) -> Vec<String> {
    let folder: PathBuf = launcher.folder(folder, Some(id)).unwrap();
    let mut names: Vec<String> =
        std::fs::read_dir(folder).unwrap().map(|e| e.unwrap().file_name().into_string().unwrap()).collect();
    names.sort();
    names
}

#[tokio::test]
async fn a_new_computer_has_one_instance_and_more_can_be_made() {
    let computer = Computer::new();
    let launcher = computer.launcher();
    let first = launcher.instances();
    assert_eq!(first.len(), 1);
    assert_eq!((first[0].choices.version.as_str(), first[0].folder.as_str()), (NEWEST, "default"));

    let made = launcher.create_instance(choices("Old times", OLDEST)).await.unwrap();
    assert_eq!(made.folder, "old_times");
    let refused = launcher.create_instance(choices("Too old", TOO_OLD)).await.unwrap_err().to_string();
    assert!(refused.contains("doesn't support Minecraft 1.21.10"), "{refused}");
    assert!(launcher.create_instance(choices("Nothing", "99.9")).await.is_err());
    // The next start of the launcher knows them.
    assert_eq!(computer.launcher().instances(), [first[0].clone(), made]);
}

#[cfg(unix)]
#[tokio::test]
async fn an_instance_plays_with_its_own_folder_memory_and_window() {
    use potent_shared::settings::DisplaySettings;

    use crate::finished;
    use crate::play::running;
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    let window = Some(DisplaySettings { width: 1000, height: 700, fullscreen: true });
    let made = Choices { memory_mb: Some(1280), window, ..choices("Small", NEWEST) };
    let id = launcher.create_instance(made).await.unwrap().id;
    // The pretend game notes how it was started in the folder it runs in; `running` looks into the usual one.
    let own = launcher.folder(Folder::Game, Some(&id)).unwrap();
    std::fs::create_dir_all(computer.data.game_dir()).unwrap();
    std::os::unix::fs::symlink(own.join("started-with.txt"), computer.data.game_dir().join("started-with.txt"))
        .unwrap();
    launcher.play_instance(&id).await.unwrap();
    running(&launcher).await;
    assert_eq!(launcher.game_status().instance.as_deref(), Some(id.as_str()));
    let text = std::fs::read_to_string(own.join("started-with.txt")).unwrap();
    let arguments: Vec<&str> = text.lines().collect();
    assert_eq!(arguments[0], "-Xmx1280M");
    assert!(arguments.windows(2).any(|pair| pair == ["--width", "1000"]));
    assert!(arguments.windows(2).any(|pair| pair[0] == "--gameDir" && pair[1] == own.to_str().unwrap()));
    assert!(arguments.iter().any(|arg| arg.starts_with("-Dfabric.modsFolder=") && arg.contains("/small/mods/")));
    assert!(std::fs::read_to_string(own.join("options.txt")).unwrap().contains("fullscreen:true"));
    assert!(find(&launcher, &id).last_played.is_some());

    let refused = launcher.remove_instance(&id).unwrap_err().to_string();
    assert_eq!(refused, "This instance is running. Close Minecraft first.");
    // The console can read what the game prints.
    let log = launcher.logs().remove(0);
    assert!(launcher.read_log(&log.name, None).unwrap().text.contains("The pretend game has started"));

    tokio::time::sleep(std::time::Duration::from_millis(1100)).await;
    std::fs::write(own.join("end-with.txt"), "0").unwrap();
    assert_eq!(finished(&launcher).await.error, None);
    let seconds = find(&launcher, &id).seconds_played;
    assert!((1..30).contains(&seconds), "{seconds}");
    launcher.remove_instance(&id).unwrap();
    assert!(!own.exists() && launcher.instances().len() == 1);
}

#[tokio::test]
async fn modrinth_can_be_searched() {
    let computer = Computer::new();
    let launcher = computer.launcher();
    let search = async |kind, text: &str, version: Option<&str>| {
        let (text, version) = (text.to_string(), version.map(str::to_string));
        let search = Search { kind, text, version, category: None, sort: Sort::Downloads, offset: 0 };
        let hits = launcher.search_modrinth(&search).await.unwrap();
        assert_eq!(hits.total_hits as usize, hits.hits.len());
        hits.hits.into_iter().map(|hit| hit.title).collect::<Vec<_>>()
    };
    assert_eq!(search(Kind::Mod, "minimap", Some(NEWEST)).await, ["Tiny Minimap"]);
    assert_eq!(search(Kind::Mod, "", Some(OLDEST)).await, ["Tiny Minimap", "Only For The Old", "YetAnotherConfigLib"]);
    assert_eq!(search(Kind::ResourcePack, "", None).await, ["Soft Stones"]);
    assert_eq!(search(Kind::Shader, "\"& =?", None).await, [""; 0]);
    // Without the internet, what was seen before is still there.
    computer.services.stop();
    assert_eq!(search(Kind::ResourcePack, "", None).await, ["Soft Stones"]);
}

#[tokio::test]
async fn a_mod_comes_with_the_mods_it_needs() {
    let computer = Computer::new();
    let launcher = computer.launcher();
    let id = launcher.instances()[0].id.clone();
    let installed = launcher.install_from_modrinth(&id, Kind::Mod, "minimap1").await.unwrap();
    assert_eq!((installed.title.as_str(), installed.version.as_str()), ("Tiny Minimap", "2.0"), "not the beta");
    assert_eq!(installed.with, ["Common Library", "Library Core"]);
    let jars = ["library1-5.3.jar", "library2-0.9.jar", "minimap1-2.0.jar"];
    assert_eq!(files(&launcher, &id, Folder::Mods), jars);
    let content = launcher.content(&id).unwrap();
    assert!(content.iter().all(|item| item.enabled && item.source.is_some()));

    let again = launcher.install_from_modrinth(&id, Kind::Mod, "minimap1").await.unwrap();
    assert!(again.unchanged && again.with.is_empty());
    launcher.set_content_enabled(&id, Kind::Mod, "minimap1-2.0.jar", false).unwrap();
    let left = launcher.remove_content(&id, Kind::Mod, "library2-0.9.jar").unwrap();
    assert_eq!(left.len(), 2);
    assert_eq!(files(&launcher, &id, Folder::Mods), ["library1-5.3.jar", "minimap1-2.0.jar.disabled"]);

    launcher.install_from_modrinth(&id, Kind::ResourcePack, "stones01").await.unwrap();
    launcher.install_from_modrinth(&id, Kind::Shader, "sunny001").await.unwrap();
    assert_eq!(files(&launcher, &id, Folder::ResourcePacks), ["stones01-3.zip"]);
    assert_eq!(files(&launcher, &id, Folder::Shaders), ["sunny001-r7.zip"]);
}

#[tokio::test]
async fn a_mod_comes_with_what_shows_its_settings() {
    let computer = Computer::new();
    let launcher = computer.launcher();
    let id = launcher.instances()[0].id.clone();
    // It calls both optional. One of them doesn't exist for this version, which doesn't matter then.
    let installed = launcher.install_from_modrinth(&id, Kind::Mod, "options1").await.unwrap();
    assert_eq!(installed.with, ["Cloth Config API"]);
    // Whoever doesn't want it can throw it away for good.
    launcher.remove_content(&id, Kind::Mod, "9s6osm5g-26.4.jar").unwrap();
    assert!(launcher.install_from_modrinth(&id, Kind::Mod, "options1").await.unwrap().unchanged);
    assert_eq!(files(&launcher, &id, Folder::Mods), ["options1-1.0.jar"]);
}

#[tokio::test]
async fn what_cannot_work_or_isnt_safe_is_refused() {
    let computer = Computer::new();
    let launcher = computer.launcher();
    let id = launcher.instances()[0].id.clone();
    let refused = async |id: &str, project: &str| {
        launcher.install_from_modrinth(id, Kind::Mod, project).await.unwrap_err().to_string()
    };
    assert_eq!(refused(&id, "oldonly1").await, "Only For The Old has no version for Minecraft 26.4.1 yet.");
    let missing = refused(&id, "lonely01").await;
    assert_eq!(missing, "Lonely needs Only For The Old, which has no version for Minecraft 26.4.1 yet.");
    assert!(refused(&id, "escape01").await.contains("a name that isn't safe"));
    assert!(refused(&id, "elsewhere").await.contains("isn't on Modrinth's own server"));
    assert!(refused(&id, "../search").await.contains("no valid id"));

    let vanilla = Choices { loader: Loader::Vanilla, ..choices("Plain", NEWEST) };
    let plain = launcher.create_instance(vanilla).await.unwrap().id;
    assert!(refused(&plain, "minimap1").await.contains("without Fabric"));

    // Damaged on the way, again and again.
    computer.services.fail("/modrinth/cdn/minimap1", Fault::Corrupt, 99);
    refused(&id, "minimap1").await;
    let names = files(&launcher, &id, Folder::Mods);
    assert!(!names.iter().any(|name| name.starts_with("minimap1")), "{names:?}");
    computer.services.clear_faults();
    launcher.install_from_modrinth(&id, Kind::Mod, "minimap1").await.unwrap();
    assert_eq!(files(&launcher, &id, Folder::Mods).len(), 3);
}

#[tokio::test]
async fn mods_are_brought_up_to_date() {
    let computer = Computer::new();
    let launcher = computer.launcher();
    let id = launcher.instances()[0].id.clone();
    let mods = launcher.folder(Folder::Mods, Some(&id)).unwrap();
    let put = |name: &str, bytes: &[u8]| std::fs::write(mods.join(name), bytes).unwrap();
    assert_eq!(launcher.content_updates(&id).await.unwrap(), []);
    // One that the player has put there, one that is a beta and switched off, and one that nobody knows.
    put("my map.jar", &potent_fake_services::modrinth::file("minimap1", "1.9"));
    put("library1-5.2-beta.jar.disabled", &potent_fake_services::modrinth::file("library1", "5.2-beta"));
    put("own.jar", b"mine");

    let updates = launcher.content_updates(&id).await.unwrap();
    let short: Vec<_> = updates.iter().map(|u| (u.file.as_str(), u.from.as_str(), u.to.as_str())).collect();
    assert_eq!(
        short,
        [("library1-5.2-beta.jar", "5.2-beta", "5.3"), ("my map.jar", "1.9", "2.0")],
        "no beta for a release"
    );
    let content = launcher.content(&id).unwrap();
    let known = content.iter().filter(|item| item.source.is_some()).count();
    assert_eq!((content.len(), known), (3, 2), "it knows now where they are from");

    // Only the map, but that needs the newer library, which stays off.
    let done = launcher.update_content(&id, &[(Kind::Mod, "my map.jar".to_string())]).await.unwrap();
    assert_eq!(done.len(), 1);
    let expected = ["library1-5.3.jar.disabled", "library2-0.9.jar", "minimap1-2.0.jar", "own.jar"];
    assert_eq!(files(&launcher, &id, Folder::Mods), expected);
    assert_eq!(launcher.content_updates(&id).await.unwrap(), []);
    // Without the internet, it says so.
    computer.services.stop();
    assert!(launcher.content_updates(&id).await.is_err());
}

#[tokio::test]
async fn a_library_that_is_there_does_not_come_twice() {
    let computer = Computer::new();
    let launcher = computer.launcher();
    let id = launcher.instances()[0].id.clone();
    let mods = launcher.folder(Folder::Mods, Some(&id)).unwrap();
    std::fs::write(mods.join("lib.jar"), potent_fake_services::modrinth::file("library1", "5.3")).unwrap();
    let installed = launcher.install_from_modrinth(&id, Kind::Mod, "minimap1").await.unwrap();
    assert_eq!(installed.with, ["Library Core"]);
    assert_eq!(files(&launcher, &id, Folder::Mods), ["lib.jar", "library2-0.9.jar", "minimap1-2.0.jar"]);
}

use std::path::PathBuf;
use std::time::Duration;

use potent_fake_services::{FABRIC, Fault, NEWEST, OLDEST, TOO_OLD};
use potent_launcher_core::Launcher;
use potent_launcher_core::game::{Activity, JobReport};
use potent_launcher_core::install::InstallRecord;
use potent_shared::settings::Loader;

use crate::{Computer, Usual, finished, wait_for};

const ASM: &str = "libraries/org/ow2/asm/asm/9.9/asm-9.9.jar";

/// Install a version and expect it to work.
async fn install(launcher: &Launcher, version: &str) {
    launcher.install_version(version.to_string()).await.unwrap();
    assert_eq!(finished(launcher).await.error, None);
}

/// Install a version and return why it failed.
async fn failure(launcher: &Launcher, version: &str) -> String {
    launcher.install_version(version.to_string()).await.unwrap();
    finished(launcher).await.error.expect("it fails")
}

async fn record(launcher: &Launcher, version: &str) -> InstallRecord {
    let installed = launcher.installed_versions().await.unwrap();
    installed.into_iter().find(|record| record.version == version).expect("it is installed")
}

/// Requests for the files of a version, as opposed to the lists that say which files there are.
fn file_requests(computer: &Computer) -> Vec<String> {
    let mut requests = computer.services.take_requests();
    requests.retain(|path| {
        ["/assets/", "/libraries/", "/client.jar", "/maven/"].iter().any(|part| path.contains(part))
            || (path.starts_with("/mojang/java/") && !path.ends_with(".json"))
    });
    requests
}

#[tokio::test]
async fn a_first_install_gets_everything_and_the_next_start_nothing() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    assert!(launcher.installed_versions().await.unwrap().is_empty());
    install(&launcher, NEWEST).await;

    let installed = record(&launcher, NEWEST).await;
    assert!(installed.complete);
    assert_eq!(installed.fabric_loader.as_deref(), Some(FABRIC), "the newest stable one");
    assert_eq!(installed.java_runtime.as_deref(), Some("java-runtime-epsilon/25.0.5"));
    assert!(installed.size_bytes > 1_200_000);
    assert!(file_requests(&computer).len() > 150);
    for file in [ASM, "versions/26.4.1/26.4.1.jar", "assets/indexes/36.json"] {
        assert!(computer.data.root().join(file).is_file(), "{file}");
    }
    assert!(!computer.data.root().join("libraries/org/ow2/asm/asm/9.6").exists(), "Fabric brings a newer one");
    #[cfg(target_os = "linux")]
    {
        use std::os::unix::fs::PermissionsExt;
        let java = computer.data.runtimes_dir().join("java-runtime-epsilon/25.0.5");
        assert!(java.join("bin/java").metadata().unwrap().permissions().mode() & 0o100 != 0);
        assert_eq!(std::fs::read_to_string(java.join("legal/java.sql/LICENSE")).unwrap(), "pretend licence\n");
        let natives = computer.files().iter().filter(|f| f.to_string_lossy().contains("natives-")).count();
        assert_eq!(natives, 1, "only the one for this system");
    }

    // Again, also after restarting the launcher: everything is there, and nobody has to be asked.
    install(&launcher, NEWEST).await;
    install(&computer.launcher(), NEWEST).await;
    assert_eq!(computer.services.take_requests(), Vec::<String>::new());
    assert_eq!(record(&launcher, NEWEST).await, installed);
}

/// Stop an install in the middle, then continue it. `kill` stands for a crash or a power cut: the
/// launcher gets no chance to tidy up.
fn interrupted_install(kill: bool) {
    let computer = Computer::with_big_files(2_000_000);
    let runtime = tokio::runtime::Runtime::new().unwrap();
    let launcher = runtime.block_on(async {
        let launcher = computer.signed_in().await;
        computer.services.set_pace(Some(1_500_000));
        launcher.install_version(NEWEST.to_string()).await.unwrap();
        let progress = wait_for(
            &launcher,
            |status| matches!(&status.activity, Activity::Downloading { progress, .. } if progress.files_done >= 30),
        );
        let Activity::Downloading { progress, .. } = progress.await.activity else { unreachable!() };
        assert!(progress.bytes_done > 0 && progress.bytes_done < progress.bytes_total, "{progress:?}");
        if !kill {
            launcher.cancel_install();
            let status = finished(&launcher).await;
            assert_eq!(status.error, None, "cancelling is not an error");
        }
        launcher
    });
    runtime.shutdown_timeout(Duration::from_millis(200));
    drop(launcher);

    let before = computer.files();
    let is_asset = |file: &&PathBuf| file.starts_with("assets/objects") && !file.to_string_lossy().ends_with(".part");
    let kept: Vec<PathBuf> = before.iter().filter(is_asset).cloned().collect();
    assert!((20..140).contains(&kept.len()), "{} assets", kept.len());
    computer.services.set_pace(None);
    computer.services.take_requests();

    tokio::runtime::Runtime::new().unwrap().block_on(async {
        let launcher = computer.launcher();
        assert!(!record(&launcher, NEWEST).await.complete);
        install(&launcher, NEWEST).await;
        assert!(record(&launcher, NEWEST).await.complete);
    });
    let requests = file_requests(&computer);
    for file in kept {
        let name = file.file_name().unwrap().to_string_lossy().into_owned();
        assert!(!requests.iter().any(|request| request.ends_with(&name)), "{name} was downloaded twice");
    }
    assert!(!computer.files().iter().any(|file| file.to_string_lossy().ends_with(".part")), "no leftovers");
}

#[test]
fn a_cancelled_install_continues_where_it_stopped() {
    interrupted_install(false);
}

#[test]
fn an_install_survives_a_crash() {
    interrupted_install(true);
}

#[tokio::test]
async fn damaged_files_are_repaired() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    install(&launcher, NEWEST).await;
    file_requests(&computer);

    let root = computer.data.root();
    let asm = std::fs::read(root.join(ASM)).unwrap();
    let damaged: Vec<u8> = asm.iter().map(|byte| byte ^ 1).collect();
    std::fs::write(root.join(ASM), &damaged).unwrap();
    std::fs::File::options().write(true).open(root.join("versions/26.4.1/26.4.1.jar")).unwrap().set_len(1000).unwrap();
    let asset = computer.files().into_iter().find(|file| file.starts_with("assets/objects")).unwrap();
    std::fs::remove_file(root.join(&asset)).unwrap();

    launcher.repair_version(NEWEST.to_string()).await.unwrap();
    let status = finished(&launcher).await;
    assert_eq!(status.error, None);
    let Some(JobReport::Installed { files, added, repaired, .. }) = status.report else { panic!("{status:?}") };
    assert_eq!((added, repaired), (1, 2));
    assert!(files > 150);
    let mut repaired = file_requests(&computer);
    repaired.sort();
    let asset_name = asset.file_name().unwrap().to_string_lossy();
    assert_eq!(repaired.len(), 3, "{repaired:?}");
    assert!(
        repaired[0].ends_with("asm-9.9.jar") && repaired[2].ends_with(&*asset_name)
            || repaired[1].ends_with(&*asset_name)
    );
    assert_eq!(std::fs::read(root.join(ASM)).unwrap(), asm);

    // The quick check before every start notices a changed file too, unless the change is hidden...
    std::fs::write(root.join(ASM), &damaged).unwrap();
    install(&launcher, NEWEST).await;
    assert_eq!(std::fs::read(root.join(ASM)).unwrap(), asm);
    // ...behind the old time. That is what "Repair" is for.
    let time = root.join(ASM).metadata().unwrap().modified().unwrap();
    std::fs::write(root.join(ASM), &damaged).unwrap();
    std::fs::File::options().write(true).open(root.join(ASM)).unwrap().set_modified(time).unwrap();
    install(&launcher, NEWEST).await;
    assert_eq!(std::fs::read(root.join(ASM)).unwrap(), damaged);
    launcher.repair_version(NEWEST.to_string()).await.unwrap();
    finished(&launcher).await;
    assert_eq!(std::fs::read(root.join(ASM)).unwrap(), asm);
}

#[tokio::test]
async fn temporary_problems_are_overcome() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    computer.services.fail("/mojang/assets/", Fault::Status(503), 5);
    computer.services.fail("/client.jar", Fault::Cut, 2);
    computer.services.fail("/lib/modules", Fault::Corrupt, 1);
    computer.services.fail("/maven/net/fabricmc/fabric-loader/0.20.1/fabric-loader-0.20.1.jar", Fault::Status(429), 1);
    install(&launcher, NEWEST).await;
    launcher.repair_version(NEWEST.to_string()).await.unwrap();
    finished(&launcher).await;
    let requests = file_requests(&computer);
    assert_eq!(requests.iter().filter(|path| path.ends_with("/client.jar")).count(), 3);
    assert_eq!(requests.iter().filter(|path| path.ends_with("/lib/modules")).count(), 2);
}

#[tokio::test]
async fn lasting_problems_are_explained_and_nothing_wrong_is_kept() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    computer.services.fail("asm-9.9.jar", Fault::Status(404), 1000);
    let error = failure(&launcher, NEWEST).await;
    assert!(error.contains("doesn't have asm-9.9.jar (HTTP 404)"), "{error}");
    assert_eq!(computer.services.take_requests().iter().filter(|r| r.ends_with("asm-9.9.jar")).count(), 1);
    assert!(!record(&launcher, NEWEST).await.complete);

    computer.services.clear_faults();
    computer.services.fail("asm-9.9.jar", Fault::Corrupt, 1000);
    let error = failure(&launcher, NEWEST).await;
    assert!(error.starts_with("asm-9.9.jar from") && error.contains("checksum is wrong"), "{error}");
    assert!(!computer.data.root().join(ASM).exists());

    computer.services.clear_faults();
    install(&launcher, NEWEST).await;
    assert!(record(&launcher, NEWEST).await.complete);
}

#[tokio::test]
async fn removing_a_version_keeps_what_the_others_use() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    install(&launcher, OLDEST).await;
    let only_oldest = computer.files();
    install(&launcher, NEWEST).await;
    let world = computer.data.game_dir().join("saves/My World/level.dat");
    let mod_file = computer.data.mods_dir(OLDEST).join("some-mod.jar");
    for file in [&world, &mod_file] {
        std::fs::create_dir_all(file.parent().unwrap()).unwrap();
        std::fs::write(file, b"mine").unwrap();
    }

    let size = || -> u64 {
        let files = computer.files().into_iter().filter(|file| !file.starts_with("cache"));
        let details = files.map(|file| computer.data.root().join(file).symlink_metadata().unwrap());
        details.filter(|file| file.is_file()).map(|file| file.len()).sum()
    };
    let before = size();
    launcher.remove_version(OLDEST.to_string()).unwrap();
    let report = finished(&launcher).await.report;
    let freed_bytes = before - size();
    assert_eq!(report, Some(JobReport::Removed { version: OLDEST.to_string(), freed_bytes }));
    let versions: Vec<String> =
        launcher.installed_versions().await.unwrap().into_iter().map(|record| record.version).collect();
    assert_eq!(versions, [NEWEST]);
    assert!(world.exists() && mod_file.exists());
    let after = computer.files();
    let has =
        |files: &[PathBuf], part: &str| files.iter().any(|f| f.to_string_lossy().replace('\\', "/").contains(part));
    let gone = |part: &str| {
        assert!(has(&only_oldest, part), "{part} was there");
        assert!(!has(&after, part), "{part} is still there");
    };
    for part in ["versions/1.21.11", "java-runtime-delta", "indexes/29.json", "lwjgl-29.0.0"] {
        gone(part);
    }
    file_requests(&computer);
    launcher.repair_version(NEWEST.to_string()).await.unwrap();
    assert_eq!(finished(&launcher).await.error, None);
    assert_eq!(file_requests(&computer), Vec::<String>::new(), "nothing of the other version was removed");

    launcher.remove_version(NEWEST.to_string()).unwrap();
    finished(&launcher).await;
    let left = computer.files();
    let shared = left.iter().filter(|file| {
        ["versions", "libraries", "assets", "runtimes", "natives"].iter().any(|folder| file.starts_with(folder))
    });
    assert_eq!(shared.count(), 0, "{left:?}");
    assert!(world.exists() && mod_file.exists());
    launcher.remove_version(NEWEST.to_string()).unwrap();
    assert!(finished(&launcher).await.error.unwrap().contains("is not installed"));
}

#[tokio::test]
async fn an_installed_version_needs_no_internet_to_be_checked() {
    let computer = Computer::new();
    drop({
        let launcher = computer.signed_in().await;
        install(&launcher, NEWEST).await;
        launcher
    });
    // The saved lists are old enough to be asked for again.
    let old = std::time::SystemTime::now() - Duration::from_secs(40 * 24 * 3600);
    for file in ["version_manifest_v2.json", "java_runtimes.json", "fabric_loader_versions.json"] {
        let path = computer.data.cache_dir().join(file);
        std::fs::File::options().write(true).open(&path).unwrap().set_modified(old).unwrap();
    }
    computer.services.stop();
    let launcher = computer.launcher();
    install(&launcher, NEWEST).await;
    assert!(failure(&launcher, OLDEST).await.contains("Could not reach"));
}

#[tokio::test]
async fn versions_nobody_tested_are_refused() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    // Neither when an instance is made, nor if its file says so.
    let refused = async |version: &str| launcher.install_version(version.to_string()).await.unwrap_err().to_string();
    assert!(refused(TOO_OLD).await.contains("doesn't support Minecraft 1.21.10"));
    assert!(refused("../../etc").await.contains("is not in Mojang's version list"));
    let file = computer.data.instances_file();
    let edited = std::fs::read_to_string(&file).unwrap().replace(NEWEST, TOO_OLD);
    std::fs::write(&file, edited).unwrap();
    let reopened = computer.launcher();
    reopened.play_instance("default").await.unwrap();
    assert!(finished(&reopened).await.error.unwrap().contains("1.21.11 and newer"));
    assert!(launcher.installed_versions().await.unwrap().is_empty());
    let catalog = launcher.versions(false).await.unwrap();
    let supported = |id: &str| catalog.versions.iter().find(|version| version.id == id).unwrap().supported;
    assert!(supported(NEWEST) && supported(OLDEST) && !supported(TOO_OLD));
}

/// Except if the client mod needs a newer one, see `client_mod::fabric_is_updated_if_the_mod_needs_it`.
#[tokio::test]
async fn plain_fabric_changes_only_when_asked() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    // Vanilla first.
    let mut settings = launcher.settings().await.settings;
    settings.game.loader = Loader::Vanilla;
    launcher.save_settings(settings.clone()).await.unwrap();
    install(&launcher, NEWEST).await;
    assert_eq!(record(&launcher, NEWEST).await.fabric_loader, None);

    // As if it had been installed when 0.19.2 was the newest.
    let file = computer.data.versions_dir().join("26.4.1/install.json");
    let text = std::fs::read_to_string(&file).unwrap();
    std::fs::write(&file, text.replace("\"fabric_loader\": null", "\"fabric_loader\": \"0.19.2\"")).unwrap();
    settings.game.loader = Loader::Fabric;
    settings.game.client_mod = false;
    launcher.save_settings(settings).await.unwrap();
    install(&launcher, NEWEST).await;
    assert_eq!(record(&launcher, NEWEST).await.fabric_loader.as_deref(), Some("0.19.2"));

    launcher.update_fabric(NEWEST.to_string()).await.unwrap();
    assert_eq!(finished(&launcher).await.error, None);
    assert_eq!(record(&launcher, NEWEST).await.fabric_loader.as_deref(), Some(FABRIC));
    let jars: Vec<PathBuf> =
        computer.files().into_iter().filter(|file| file.to_string_lossy().contains("fabric-loader-0.")).collect();
    assert_eq!(jars.len(), 1, "the old loader is cleaned up: {jars:?}");
}

#[tokio::test]
async fn two_launchers_dont_install_at_the_same_time() {
    let computer = Computer::with_big_files(2_000_000);
    let first = computer.signed_in().await;
    let second = computer.launcher();
    computer.services.set_pace(Some(500_000));
    first.install_version(NEWEST.to_string()).await.unwrap();
    wait_for(&first, |status| matches!(status.activity, Activity::Downloading { .. })).await;

    let error = failure(&second, OLDEST).await;
    assert!(error.contains("Another Potent Client window"), "{error}");
    let error = first.install_version(OLDEST.to_string()).await.unwrap_err().to_string();
    assert!(error.contains("still busy"), "{error}");
    first.cancel_install();
    finished(&first).await;
    computer.services.set_pace(None);
    install(&second, OLDEST).await;
}

#[tokio::test]
async fn a_disk_problem_names_the_place() {
    let computer = Computer::new();
    let launcher = computer.signed_in().await;
    std::fs::write(computer.data.libraries_dir(), b"a file where a folder should be").unwrap();
    let error = failure(&launcher, NEWEST).await;
    assert!(error.starts_with("File problem at") && error.contains("libraries"), "{error}");
}

#[cfg(not(feature = "demo"))]
#[tokio::test]
async fn installing_needs_an_account() {
    let computer = Computer::new();
    let launcher = computer.launcher();
    let error = launcher.install_version(NEWEST.to_string()).await.unwrap_err().to_string();
    assert!(error.contains("Sign in first"), "{error}");
    assert!(launcher.play().await.unwrap_err().to_string().contains("Sign in first"));
    assert!(computer.sign_in(&launcher, potent_fake_services::Person::BedrockOnly).await.is_err());
    assert!(launcher.play().await.is_err());
    assert_eq!(file_requests(&computer), Vec::<String>::new());
}

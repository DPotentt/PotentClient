//! Starts the real game in Mojang's demo mode, on the real screen. Ignored by default. Run with:
//! POTENT_LIVE_DIR=/some/folder cargo test --release -p potent-launcher-core --features demo \
//!   --test live_launch -- --ignored --nocapture
//! `POTENT_LIVE_SECONDS` sets how long the game stays open. `POTENT_LIVE_LOADER=potent` adds the client
//! mod, `vanilla` leaves out Fabric. `POTENT_LIVE_GRAPHICS=potent_wgpu` starts it with our own renderer.
//! `POTENT_LIVE_WINDOW=1920x1080` sets the size of its window. `POTENT_LIVE_JVM_ARGS` are more arguments for Java.
//! `POTENT_LIVE_UNTIL` closes the game as soon as its log has this text, and says when that was
//! (`benchmarks/game-start.py`). Installs the version first if needed (about 730 MB).
#![cfg(feature = "demo")]

use std::path::Path;
use std::sync::Arc;
use std::time::{Duration, Instant};

use potent_launcher_core::account_line::AccountLine;
use potent_launcher_core::auth::accounts::Accounts;
use potent_launcher_core::auth::token_store::MemoryStore;
use potent_launcher_core::client_mod::{self, ModStatus};
use potent_launcher_core::downloads::Check;
use potent_launcher_core::endpoints::Endpoints;
use potent_launcher_core::friends::Friends;
use potent_launcher_core::game::{Activity, Game, PlayOptions};
use potent_launcher_core::http::{Http, Transport};
use potent_launcher_core::install::{FabricChoice, InstallOptions, Installer};
use potent_launcher_core::instances::Instances;
use potent_launcher_core::launch::Player;
use potent_launcher_core::plus::Plus;
use potent_shared::paths::DataDir;
use potent_shared::settings::{JvmArgsMode, MemoryMode, Settings};
use tokio::sync::watch;

/// What Mojang recommends for 26.4.1 on Linux. Arguments of one's own take its place in the launcher, so it comes again here.
const USUAL_JVM_ARGS: &str = "-XX:ErgoHeapSizeLimit=4G -XX:MaxRAMPercentage=25 -XX:+UseCompactObjectHeaders \
    -XX:+AlwaysPreTouch -XX:+UseStringDeduplication -XX:+UseZGC";

fn variable(name: &str, default: &str) -> String {
    std::env::var(name).unwrap_or_else(|_| default.to_string())
}

/// Waits until the game has written this to its log. Without a text, for ever.
async fn printed(log: &Path, text: Option<&str>) {
    let Some(text) = text else { return std::future::pending().await };
    while !std::fs::read_to_string(log).is_ok_and(|output| output.contains(text)) {
        tokio::time::sleep(Duration::from_millis(5)).await;
    }
}

#[tokio::test(flavor = "multi_thread")]
#[ignore = "opens the real game"]
async fn the_real_demo_starts_and_closes() {
    let folder = std::env::var_os("POTENT_LIVE_DIR").expect("set POTENT_LIVE_DIR to the folder to install into");
    let seconds: u64 = variable("POTENT_LIVE_SECONDS", "30").parse().unwrap();
    let data = DataDir::at(folder);
    data.ensure().unwrap();
    let http = Http::new(data.cache_dir(), Transport::HttpsOnly).unwrap();
    let client = Transport::HttpsOnly.download_client().unwrap();
    let installer = Installer::new(data.clone(), http, Endpoints::default(), client);
    let mut settings = Settings::default();
    settings.memory.mode = MemoryMode::Manual;
    settings.memory.max_mb = 2048;
    settings.graphics.backend = serde_json::from_value(variable("POTENT_LIVE_GRAPHICS", "auto").into()).unwrap();
    if let Ok(size) = std::env::var("POTENT_LIVE_WINDOW") {
        let (width, height) = size.split_once('x').expect("such as 1920x1080");
        (settings.display.width, settings.display.height) = (width.parse().unwrap(), height.parse().unwrap());
    }
    if let Ok(more) = std::env::var("POTENT_LIVE_JVM_ARGS") {
        settings.java.jvm_args_mode = JvmArgsMode::Custom;
        settings.java.custom_jvm_args = format!("{USUAL_JVM_ARGS} {more}");
    }
    let settings = watch::Sender::new(settings);
    // Nobody is signed in.
    let client = Transport::HttpsOnly.account_client().unwrap();
    let keyring = Arc::<MemoryStore>::default();
    let (endpoints, https) = (Endpoints::default(), Transport::HttpsOnly);
    let accounts = Arc::new(Accounts::load(data.accounts_file(), client, endpoints.clone(), keyring.clone()));
    let friends = Friends::new(&endpoints, https, Arc::clone(&accounts), keyring.clone()).unwrap();
    let http = Http::new(data.cache_dir(), https).unwrap();
    let plus = Plus::new(&endpoints, https, http, data.clone(), Arc::clone(&accounts), keyring).unwrap();
    let line = Arc::new(AccountLine::new(accounts, Arc::new(friends), Arc::new(plus)).unwrap());
    let instances = Arc::new(Instances::load(data.clone(), Vec::new).0);
    let game = Game::new(data.clone(), installer, settings.subscribe(), None, line, instances);

    let loader = variable("POTENT_LIVE_LOADER", "fabric");
    let fabric = (loader != "vanilla").then_some(FabricChoice::Keep);
    let version = variable("POTENT_LIVE_VERSION", "26.4.1");
    let client_mod = (loader == "potent").then(|| {
        let found = client_mod::BUNDLED.iter().find(|client_mod| client_mod.supports(&version));
        *found.expect("run ./gradlew bundle in client/ first")
    });
    let least_java = client_mod.map(|_| client_mod::JAVA);
    let install = InstallOptions { version, fabric, java: None, least_java, check: Check::Quick };
    let start = Instant::now();
    game.play(PlayOptions { install, client_mod, instance: None }, async { Ok(Player::Demo) }).unwrap();

    let mut status = game.watch();
    let state = status.wait_for(|s| matches!(s.activity, Activity::Running { .. } | Activity::Idle)).await.unwrap();
    let started = Instant::now();
    println!("after {} ms: {:?}", start.elapsed().as_millis(), *state);
    drop(state);

    let note = std::fs::read(data.running_game_file()).unwrap();
    let log = serde_json::from_slice::<serde_json::Value>(&note).unwrap()["log"].as_str().unwrap().to_string();
    let until = std::env::var("POTENT_LIVE_UNTIL").ok();
    let ended_alone = tokio::time::timeout(Duration::from_secs(seconds), async {
        tokio::select! {
            ended = status.wait_for(|status| status.activity == Activity::Idle) => ended.is_ok(),
            () = printed(Path::new(&log), until.as_deref()) => {
                println!("printed after {} ms", started.elapsed().as_millis());
                false
            }
        }
    });
    if !ended_alone.await.unwrap_or(false) {
        // The mod answers with the first screen, a moment after the log's last line about loading.
        let answered = status.wait_for(|status| match &status.activity {
            Activity::Running { client_mod, .. } => client_mod != &Some(ModStatus::Starting),
            _ => true,
        });
        let _ = tokio::time::timeout(Duration::from_secs(5), answered).await;
        println!("asking the game to close");
        let asked = Instant::now();
        game.stop(false);
        let closed =
            tokio::time::timeout(Duration::from_secs(20), status.wait_for(|status| status.activity == Activity::Idle));
        if closed.await.is_err() {
            println!("it did not close within 20 s; ending it by force");
            game.stop(true);
            status.wait_for(|status| status.activity == Activity::Idle).await.unwrap();
        }
        println!("closed after {} ms", asked.elapsed().as_millis());
    }
    let status = game.status();
    println!("{status:#?}");
    assert_eq!(status.error, None);
    let exit = status.last_exit.expect("the game ran");
    assert!(!exit.crashed);
    assert_eq!(matches!(exit.client_mod, Some(ModStatus::Ready { .. })), client_mod.is_some(), "it needs about 10 s");
}

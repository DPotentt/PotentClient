//! A real install from Mojang and Fabric: about 730 MB for one version. Ignored by default. Run with:
//! POTENT_LIVE_DIR=/some/folder cargo test --release -p potent-launcher-core --test live_install -- --ignored --nocapture
//! The folder is kept, so later runs only check it.

use std::sync::Arc;
use std::sync::atomic::Ordering;
use std::time::{Duration, Instant};

use potent_launcher_core::downloads::{Check, Counters};
use potent_launcher_core::endpoints::Endpoints;
use potent_launcher_core::http::{Http, Transport};
use potent_launcher_core::install::{FabricChoice, InstallOptions, Installer};
use potent_shared::paths::DataDir;
use tokio_util::sync::CancellationToken;

#[tokio::test(flavor = "multi_thread")]
#[ignore = "downloads about 730 MB from Mojang"]
async fn installs_a_real_version() {
    let folder = std::env::var_os("POTENT_LIVE_DIR").expect("set POTENT_LIVE_DIR to the folder to install into");
    let version = std::env::var("POTENT_LIVE_VERSION").unwrap_or_else(|_| "26.4.1".to_string());
    let data = DataDir::at(folder);
    data.ensure().unwrap();
    let http = Http::new(data.cache_dir(), Transport::HttpsOnly).unwrap();
    let client = Transport::HttpsOnly.download_client().unwrap();
    let installer = Installer::new(data.clone(), http, Endpoints::default(), client);
    let mut options = InstallOptions {
        version: version.clone(),
        fabric: Some(FabricChoice::Keep),
        java: None,
        least_java: None,
        check: Check::Quick,
    };

    let counters = Arc::<Counters>::default();
    let shown = Arc::clone(&counters);
    let progress = tokio::spawn(async move {
        loop {
            tokio::time::sleep(Duration::from_secs(5)).await;
            println!(
                "  {}/{} files, {}/{} MB",
                shown.files_done.load(Ordering::Relaxed),
                shown.files_total.load(Ordering::Relaxed),
                shown.bytes_done.load(Ordering::Relaxed) / 1_000_000,
                shown.bytes_total.load(Ordering::Relaxed) / 1_000_000
            );
        }
    });
    let start = Instant::now();
    let game = installer.prepare(&options, &counters, &CancellationToken::new()).await.unwrap();
    progress.abort();
    println!("install: {:?} in {:.1} s", game.outcome, start.elapsed().as_secs_f64());
    assert!(game.java.is_file());

    let start = Instant::now();
    let again = installer.prepare(&options, &Arc::default(), &CancellationToken::new()).await.unwrap();
    println!("quick check: {:?} in {:.0} ms", again.outcome, start.elapsed().as_secs_f64() * 1000.0);
    assert_eq!((again.outcome.added, again.outcome.repaired), (0, 0));

    options.check = Check::Full;
    let start = Instant::now();
    let full = installer.prepare(&options, &Arc::default(), &CancellationToken::new()).await.unwrap();
    println!("full check: {:?} in {:.0} ms", full.outcome, start.elapsed().as_secs_f64() * 1000.0);
    assert_eq!((full.outcome.added, full.outcome.repaired), (0, 0));

    let java = potent_launcher_core::java::inspect(&game.java, "test").await.unwrap();
    println!("java: {} ({:?})", java.version, java.vendor);
    assert_eq!(java.major, game.resolved.java.major_version);
    println!("installed: {:?}", installer.installed());
}

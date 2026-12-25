//! Tests against the real Mojang and Fabric services. They need the internet, so they are ignored by
//! default. Run them with: cargo test -p potent-launcher-core --test live -- --ignored

use potent_launcher_core::Launcher;
use potent_launcher_core::http::Origin;
use potent_shared::paths::DataDir;

fn launcher() -> (tempfile::TempDir, Launcher) {
    let dir = tempfile::tempdir().unwrap();
    let launcher = Launcher::new(DataDir::at(dir.path())).unwrap();
    (dir, launcher)
}

#[tokio::test]
#[ignore = "needs the internet"]
async fn version_catalog_from_mojang_and_fabric() {
    let (_dir, launcher) = launcher();
    let catalog = launcher.versions(true).await.unwrap();
    assert_eq!(catalog.manifest_origin, Origin::Network);
    assert!(catalog.fabric_error.is_none(), "{:?}", catalog.fabric_error);
    assert!(catalog.versions.len() > 500);
    let latest = catalog.versions.iter().find(|v| v.id == catalog.latest_release).unwrap();
    assert_eq!(latest.fabric, Some(true), "Fabric should support the latest release");
    assert!(catalog.fabric_loader.is_some());

    // The second call within 10 minutes comes from the cache.
    let again = launcher.versions(false).await.unwrap();
    assert!(matches!(again.manifest_origin, Origin::Cache { stale: false, .. }));
}

#[tokio::test]
#[ignore = "needs the internet"]
async fn version_details_are_checksum_verified() {
    let (dir, launcher) = launcher();
    let catalog = launcher.versions(false).await.unwrap();
    let details = launcher.version_details(&catalog.latest_release).await.unwrap();
    assert!(details.java_major.unwrap_or(0) >= 21, "{details:?}");
    let cached = dir.path().join("cache/versions").join(format!("{}.json", details.id));
    let bytes = std::fs::read(cached).unwrap();
    assert_eq!(potent_launcher_core::fsutil::sha1_hex(&bytes), details.sha1);
}

#[tokio::test]
#[ignore = "needs the internet"]
async fn news_and_patch_notes() {
    let (_dir, launcher) = launcher();
    let news = launcher.news(true).await.unwrap();
    assert!(!news.data.is_empty(), "no Java Edition news in the feed");
    assert!(news.data.iter().all(|n| n.link.as_deref().is_none_or(|l| l.starts_with("https://"))));
    let notes = launcher.patch_notes(true).await.unwrap();
    assert!(!notes.data.is_empty());
    assert!(notes.data.iter().all(|n| !n.version.is_empty()));
}

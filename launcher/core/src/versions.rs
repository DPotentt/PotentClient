//! Minecraft versions from Mojang's manifest, with Fabric availability from Fabric's meta API.

use std::collections::HashSet;
use std::time::Duration;

use serde::{Deserialize, Serialize};

use crate::endpoints::Endpoints;
use crate::error::{CoreError, Result};
use crate::http::{Fetched, Http, Origin, Request};
use crate::version_json::JavaVersion;

/// Release time of Minecraft 1.21.11, the oldest version the launcher installs. Older versions use
/// older file formats and Java versions that nobody has tested here.
pub const SUPPORTED_SINCE: &str = "2025-12-09T12:23:30+00:00";

/// Version lists change rarely; refresh them at most every 10 minutes unless asked.
const LIST_MAX_AGE: Duration = Duration::from_secs(10 * 60);
/// A version's JSON never changes (its SHA-1 is in the manifest), so its cache never expires.
const DETAILS_MAX_AGE: Duration = Duration::from_secs(10 * 365 * 24 * 3600);

#[derive(Debug, Clone, Deserialize)]
pub struct Manifest {
    pub latest: Latest,
    pub versions: Vec<ManifestVersion>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct Latest {
    pub release: String,
    pub snapshot: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct ManifestVersion {
    pub id: String,
    #[serde(rename = "type")]
    pub kind: String,
    pub url: String,
    #[serde(rename = "releaseTime")]
    pub release_time: String,
    pub sha1: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct FabricGameVersion {
    pub version: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct FabricLoaderVersion {
    pub version: String,
    pub stable: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "snake_case")]
pub enum VersionKind {
    Release,
    Snapshot,
    OldBeta,
    OldAlpha,
    Other,
}

impl VersionKind {
    fn parse(kind: &str) -> Self {
        match kind {
            "release" => Self::Release,
            "snapshot" => Self::Snapshot,
            "old_beta" => Self::OldBeta,
            "old_alpha" => Self::OldAlpha,
            _ => Self::Other,
        }
    }
}

#[derive(Debug, Clone, Serialize)]
pub struct VersionEntry {
    pub id: String,
    pub kind: VersionKind,
    pub release_time: String,
    /// Whether Fabric supports this version. `None` when Fabric's list could not be loaded.
    pub fabric: Option<bool>,
    /// Whether this launcher can install it: 1.21.11 and everything after it.
    pub supported: bool,
}

#[derive(Debug, Clone, Serialize)]
pub struct VersionCatalog {
    pub latest_release: String,
    pub latest_snapshot: String,
    /// Newest first, as Mojang lists them.
    pub versions: Vec<VersionEntry>,
    /// Newest stable Fabric Loader version.
    pub fabric_loader: Option<String>,
    pub manifest_origin: Origin,
    pub manifest_fetched_at: u64,
    /// Set when Fabric's data could not be loaded; versions are still listed.
    pub fabric_error: Option<String>,
}

/// Details read from a version's own JSON file.
#[derive(Debug, Clone, Serialize)]
pub struct VersionDetails {
    pub id: String,
    pub kind: VersionKind,
    pub release_time: String,
    /// Java version Mojang specifies for this game version.
    pub java_major: Option<u32>,
    /// Name of Mojang's Java runtime component for it, such as `java-runtime-epsilon`.
    pub java_component: Option<String>,
    /// SHA-1 the file was checked against.
    pub sha1: String,
}

/// The one part of a version file needed to describe the version.
#[derive(Debug, Clone, Deserialize)]
struct VersionJson {
    #[serde(rename = "javaVersion")]
    java_version: Option<JavaVersion>,
}

impl Manifest {
    pub fn find(&self, id: &str) -> Result<&ManifestVersion> {
        self.versions
            .iter()
            .find(|v| v.id == id)
            .ok_or_else(|| CoreError::Invalid(format!("Version {id} is not in Mojang's version list.")))
    }
}

impl ManifestVersion {
    pub fn supported(&self) -> bool {
        // Mojang writes every time in the same format and time zone, so they compare as text.
        self.release_time.as_str() >= SUPPORTED_SINCE
    }
}

pub async fn fetch_manifest(http: &Http, endpoints: &Endpoints, refresh: bool) -> Result<Fetched<Manifest>> {
    http.get_json(Request {
        url: &endpoints.version_manifest,
        cache_name: "version_manifest_v2.json",
        max_age: LIST_MAX_AGE,
        sha1: None,
        refresh,
    })
    .await
}

async fn fabric_games(http: &Http, endpoints: &Endpoints, refresh: bool) -> Result<Fetched<Vec<FabricGameVersion>>> {
    http.get_json(Request {
        url: &format!("{}/versions/game", endpoints.fabric_meta),
        cache_name: "fabric_game_versions.json",
        max_age: LIST_MAX_AGE,
        sha1: None,
        refresh,
    })
    .await
}

async fn fabric_loaders(
    http: &Http,
    endpoints: &Endpoints,
    refresh: bool,
) -> Result<Fetched<Vec<FabricLoaderVersion>>> {
    http.get_json(Request {
        url: &format!("{}/versions/loader", endpoints.fabric_meta),
        cache_name: "fabric_loader_versions.json",
        max_age: LIST_MAX_AGE,
        sha1: None,
        refresh,
    })
    .await
}

fn newest_stable(loaders: &[FabricLoaderVersion]) -> Option<String> {
    loaders.iter().find(|v| v.stable).map(|v| v.version.clone())
}

/// Whether a version such as `0.19.3` is older than another.
pub fn is_older(version: &str, than: &str) -> bool {
    let numbers = |text: &str| text.split(['.', '-', '+']).map(|part| part.parse().unwrap_or(0)).collect::<Vec<u32>>();
    numbers(version) < numbers(than)
}

/// The newest stable Fabric Loader, after checking that Fabric supports the Minecraft version.
pub async fn newest_fabric_loader(http: &Http, endpoints: &Endpoints, game: &str) -> Result<String> {
    let (games, loaders) = tokio::join!(fabric_games(http, endpoints, false), fabric_loaders(http, endpoints, false));
    if !games?.data.iter().any(|v| v.version == game) {
        return Err(CoreError::Invalid(format!(
            "Fabric doesn't support Minecraft {game} yet. Pick another version or switch to Vanilla."
        )));
    }
    newest_stable(&loaders?.data)
        .ok_or_else(|| CoreError::Invalid("Fabric lists no stable loader version right now.".to_string()))
}

/// Load the version list. A Fabric failure is reported in the result instead of failing the call.
pub async fn catalog(http: &Http, endpoints: &Endpoints, refresh: bool) -> Result<VersionCatalog> {
    let (manifest, games, loaders) = tokio::join!(
        fetch_manifest(http, endpoints, refresh),
        fabric_games(http, endpoints, refresh),
        fabric_loaders(http, endpoints, refresh)
    );
    let manifest = manifest?;

    let mut fabric_error = None;
    let games = games.map(|f| f.data).map_err(|e| fabric_error = Some(e.to_string())).ok();
    let loaders = loaders
        .map(|f| f.data)
        .map_err(|e| {
            fabric_error.get_or_insert(e.to_string());
        })
        .ok();

    let mut catalog = build_catalog(&manifest.data, games.as_deref(), loaders.as_deref());
    catalog.manifest_origin = manifest.origin;
    catalog.manifest_fetched_at = manifest.fetched_at;
    catalog.fabric_error = fabric_error;
    Ok(catalog)
}

/// Combine Mojang's and Fabric's lists. Pure, so it can be tested without a network.
pub fn build_catalog(
    manifest: &Manifest,
    fabric_games: Option<&[FabricGameVersion]>,
    fabric_loaders: Option<&[FabricLoaderVersion]>,
) -> VersionCatalog {
    let fabric: Option<HashSet<&str>> = fabric_games.map(|g| g.iter().map(|v| v.version.as_str()).collect());
    VersionCatalog {
        latest_release: manifest.latest.release.clone(),
        latest_snapshot: manifest.latest.snapshot.clone(),
        versions: manifest
            .versions
            .iter()
            .map(|v| VersionEntry {
                id: v.id.clone(),
                kind: VersionKind::parse(&v.kind),
                release_time: v.release_time.clone(),
                fabric: fabric.as_ref().map(|set| set.contains(v.id.as_str())),
                supported: v.supported(),
            })
            .collect(),
        fabric_loader: fabric_loaders.and_then(newest_stable),
        manifest_origin: Origin::Network,
        manifest_fetched_at: 0,
        fabric_error: None,
    }
}

/// Fetch one version's JSON (SHA-1 checked against the manifest) and read its Java requirement.
pub async fn details(http: &Http, endpoints: &Endpoints, id: &str) -> Result<VersionDetails> {
    let manifest = fetch_manifest(http, endpoints, false).await?;
    let entry = manifest.data.find(id)?;
    let cache_name = format!("versions/{}.json", folder_name(id));
    let json: Fetched<VersionJson> = http
        .get_json(Request {
            url: &entry.url,
            cache_name: &cache_name,
            max_age: DETAILS_MAX_AGE,
            sha1: Some(&entry.sha1),
            refresh: false,
        })
        .await?;
    let java = json.data.java_version;
    Ok(VersionDetails {
        id: entry.id.clone(),
        kind: VersionKind::parse(&entry.kind),
        release_time: entry.release_time.clone(),
        java_major: java.as_ref().map(|j| j.major_version),
        java_component: java.map(|j| j.component),
        sha1: entry.sha1.clone(),
    })
}

/// A form of a version id that is safe as a file or folder name. Old ids contain spaces and other
/// characters. Never empty, never hidden, and never `..`.
pub fn folder_name(id: &str) -> String {
    let mut name: String =
        id.chars().map(|c| if c.is_ascii_alphanumeric() || matches!(c, '.' | '-' | '_') { c } else { '_' }).collect();
    if name.is_empty() || name.starts_with('.') {
        name.insert(0, '_');
    }
    name
}

#[cfg(test)]
mod tests {
    use super::*;

    const MANIFEST: &str = r#"{
        "latest": { "release": "26.4.1", "snapshot": "26.4.1" },
        "versions": [
            { "id": "26.4.1", "type": "release", "url": "https://piston-meta.mojang.com/v1/packages/aa/26.4.1.json",
              "time": "2026-12-17T14:42:22+00:00", "releaseTime": "2026-12-17T14:36:40+00:00",
              "sha1": "aa", "complianceLevel": 1 },
            { "id": "26.4.1-rc-4", "type": "snapshot", "url": "https://piston-meta.mojang.com/v1/packages/bb/x.json",
              "time": "2026-12-15T10:00:00+00:00", "releaseTime": "2026-12-15T10:00:00+00:00",
              "sha1": "bb", "complianceLevel": 1 },
            { "id": "b1.7.3", "type": "old_beta", "url": "https://piston-meta.mojang.com/v1/packages/cc/b1.7.3.json",
              "time": "2011-07-08T00:00:00+00:00", "releaseTime": "2011-07-08T00:00:00+00:00",
              "sha1": "cc", "complianceLevel": 0 }
        ]
    }"#;

    #[test]
    fn compares_versions_by_their_numbers() {
        assert!(is_older("0.19.3", "0.20.1") && is_older("0.9.9", "0.10.0") && is_older("0.20", "0.20.1"));
        assert!(!is_older("0.20.1", "0.20.1") && !is_older("0.100.0", "0.20.1") && !is_older("1.0.0", "0.20.1"));
    }

    #[test]
    fn catalog_marks_fabric_support() {
        let manifest: Manifest = serde_json::from_str(MANIFEST).unwrap();
        let games = [FabricGameVersion { version: "26.4.1".into() }];
        let loaders = [
            FabricLoaderVersion { version: "0.21.0-beta.1".into(), stable: false },
            FabricLoaderVersion { version: "0.20.1".into(), stable: true },
        ];
        let catalog = build_catalog(&manifest, Some(&games), Some(&loaders));
        assert_eq!(catalog.latest_release, "26.4.1");
        assert_eq!(catalog.versions.len(), 3);
        assert_eq!(catalog.versions[0].fabric, Some(true));
        assert_eq!(catalog.versions[1].fabric, Some(false));
        assert_eq!(catalog.versions[1].kind, VersionKind::Snapshot);
        assert_eq!(catalog.versions[2].kind, VersionKind::OldBeta);
        assert_eq!(catalog.fabric_loader.as_deref(), Some("0.20.1"));
    }

    #[test]
    fn catalog_without_fabric_data_marks_support_unknown() {
        let manifest: Manifest = serde_json::from_str(MANIFEST).unwrap();
        let catalog = build_catalog(&manifest, None, None);
        assert!(catalog.versions.iter().all(|v| v.fabric.is_none()));
        assert_eq!(catalog.fabric_loader, None);
    }

    #[test]
    fn folder_names_are_safe() {
        assert_eq!(folder_name("26.4.1-rc-4"), "26.4.1-rc-4");
        assert_eq!(folder_name("3D Shareware v1.34"), "3D_Shareware_v1.34");
        assert_eq!(folder_name("../../etc"), "_.._.._etc");
        assert_eq!(folder_name(".."), "_..");
        assert_eq!(folder_name(""), "_");
    }

    #[test]
    fn versions_from_1_21_11_on_are_supported() {
        let manifest: Manifest = serde_json::from_str(MANIFEST).unwrap();
        let catalog = build_catalog(&manifest, None, None);
        let supported: Vec<bool> = catalog.versions.iter().map(|v| v.supported).collect();
        assert_eq!(supported, [true, true, false]);
        let mut entry = manifest.versions[0].clone();
        for (time, expected) in [(SUPPORTED_SINCE, true), ("2025-10-07T09:17:23+00:00", false)] {
            entry.release_time = time.to_string();
            assert_eq!(entry.supported(), expected, "{time}");
        }
    }
}

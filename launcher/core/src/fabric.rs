//! Fabric Loader profiles: the libraries and entry point that start Minecraft with Fabric.

use std::path::Path;
use std::time::Duration;

use serde::{Deserialize, Serialize};

use crate::downloads::RemoteFile;
use crate::endpoints::Endpoints;
use crate::error::{CoreError, Result};
use crate::fsutil::safe_join;
use crate::http::{Http, Request};
use crate::versions::folder_name;

/// Fabric's launch profile for one Minecraft version and one loader version. Saved next to the
/// installed version, so later starts need no network.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct FabricProfile {
    /// Such as `fabric-loader-0.20.1-26.4.1`.
    pub id: String,
    #[serde(rename = "mainClass")]
    pub main_class: String,
    #[serde(default)]
    pub arguments: FabricArguments,
    pub libraries: Vec<FabricLibrary>,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct FabricArguments {
    #[serde(default)]
    pub game: Vec<String>,
    #[serde(default)]
    pub jvm: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct FabricLibrary {
    /// Maven coordinates.
    pub name: String,
    /// The Maven repository it comes from.
    pub url: String,
    /// Fabric leaves this out for its own two libraries; [`fetch_profile`] fills it in.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub sha1: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub size: Option<u64>,
}

impl FabricLibrary {
    /// Path in a Maven repository: `group/artifact/version/artifact-version[-classifier].jar`.
    fn maven_path(&self) -> Result<String> {
        let bad = || CoreError::Parse {
            what: "Fabric's profile".to_string(),
            message: format!("{:?} is not a library name", self.name),
        };
        let parts: Vec<&str> = self.name.split(':').collect();
        let valid = |part: &&str| {
            !part.is_empty()
                && *part != ".."
                && part.chars().all(|c| c.is_ascii_alphanumeric() || matches!(c, '.' | '-' | '_' | '+'))
        };
        if !(3..=4).contains(&parts.len()) || !parts.iter().all(valid) {
            return Err(bad());
        }
        let (group, artifact, version) = (parts[0].replace('.', "/"), parts[1], parts[2]);
        let classifier = parts.get(3).map(|c| format!("-{c}")).unwrap_or_default();
        Ok(format!("{group}/{artifact}/{version}/{artifact}-{version}{classifier}.jar"))
    }

    fn download_url(&self) -> Result<String> {
        Ok(format!("{}/{}", self.url.trim_end_matches('/'), self.maven_path()?))
    }

    pub fn to_file(&self, libraries: &Path) -> Result<RemoteFile> {
        let path = self.maven_path()?;
        let missing = |what: &str| CoreError::Parse {
            what: "Fabric's profile".to_string(),
            message: format!("{} has no {what}", self.name),
        };
        Ok(RemoteFile {
            url: self.download_url()?,
            path: safe_join(libraries, &path).ok_or_else(|| missing("usable path"))?,
            sha1: self.sha1.clone().ok_or_else(|| missing("checksum"))?,
            size: self.size,
            executable: false,
        })
    }
}

/// Download the profile and fill in the checksums Fabric leaves out, from the `.sha1` files its
/// Maven repository keeps next to every library. Without them, those two files would be the only
/// ones the launcher runs unchecked.
pub async fn fetch_profile(http: &Http, endpoints: &Endpoints, game: &str, loader: &str) -> Result<FabricProfile> {
    let url = format!("{}/versions/loader/{game}/{loader}/profile/json", endpoints.fabric_meta);
    let cache_name = format!("fabric/{}-{}.json", folder_name(game), folder_name(loader));
    let mut profile: FabricProfile = http
        .get_json(Request {
            url: &url,
            cache_name: &cache_name,
            max_age: Duration::from_secs(24 * 3600),
            sha1: None,
            refresh: false,
        })
        .await?
        .data;
    for library in &mut profile.libraries {
        if library.sha1.is_some() {
            continue;
        }
        let url = format!("{}.sha1", library.download_url()?);
        let text = http.get_text(&url).await?;
        let sha1 = text.split_whitespace().next().unwrap_or("").to_ascii_lowercase();
        if sha1.len() != 40 || !sha1.bytes().all(|b| b.is_ascii_hexdigit()) {
            return Err(CoreError::Parse { what: url, message: "it is not a SHA-1 checksum".to_string() });
        }
        library.sha1 = Some(sha1);
    }
    Ok(profile)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn library(name: &str) -> FabricLibrary {
        FabricLibrary {
            name: name.to_string(),
            url: "https://maven.fabricmc.net/".to_string(),
            sha1: Some("ada2141c0cc52ee8f5c48cd5fa4ce0e794f22236".to_string()),
            size: None,
        }
    }

    #[test]
    fn library_names_become_maven_paths() {
        let mixin = library("net.fabricmc:sponge-mixin:0.17.5+mixin.0.8.7").to_file(Path::new("/lib")).unwrap();
        assert_eq!(
            mixin.url,
            "https://maven.fabricmc.net/net/fabricmc/sponge-mixin/0.17.5+mixin.0.8.7/sponge-mixin-0.17.5+mixin.0.8.7.jar"
        );
        assert_eq!(
            mixin.path,
            Path::new("/lib/net/fabricmc/sponge-mixin/0.17.5+mixin.0.8.7/sponge-mixin-0.17.5+mixin.0.8.7.jar")
        );
        assert!(library("a:b:1:natives-linux").maven_path().unwrap().ends_with("b-1-natives-linux.jar"));
    }

    #[test]
    fn bad_library_names_are_refused() {
        for name in ["", "a:b", "a:b:..", "a:../b:1", "a:b:1/../../x", "a:b:1:c:d"] {
            assert!(library(name).maven_path().is_err(), "{name}");
        }
        let mut unchecked = library("a:b:1");
        unchecked.sha1 = None;
        assert!(unchecked.to_file(Path::new("/lib")).is_err(), "a library without a checksum must not be used");
    }
}

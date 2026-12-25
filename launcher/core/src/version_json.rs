//! Mojang's version file: the libraries, arguments, assets and Java version one Minecraft version
//! needs. [`resolve`] turns it, plus Fabric's profile, into what one launch on this computer needs.

use std::collections::HashSet;

use potent_shared::paths::DataDir;
use serde::Deserialize;

use crate::downloads::RemoteFile;
use crate::error::{CoreError, Result};
use crate::fabric::FabricProfile;
use crate::fsutil::safe_join;
use crate::rules::{self, Features, Platform, Rule};
use crate::versions::folder_name;

#[derive(Debug, Clone, Deserialize)]
pub struct VersionFile {
    pub id: String,
    #[serde(rename = "type")]
    pub kind: String,
    #[serde(rename = "mainClass")]
    pub main_class: String,
    /// Missing in versions before 1.13, which this launcher doesn't support.
    pub arguments: Option<Arguments>,
    #[serde(rename = "assetIndex")]
    pub asset_index: Option<AssetIndexRef>,
    #[serde(default)]
    pub downloads: VersionDownloads,
    #[serde(rename = "javaVersion")]
    pub java_version: Option<JavaVersion>,
    #[serde(default)]
    pub libraries: Vec<Library>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct Arguments {
    /// The JVM flags Mojang recommends for this version. Present since 26.x.
    #[serde(rename = "default-user-jvm", default)]
    pub default_user_jvm: Vec<Argument>,
    #[serde(default)]
    pub jvm: Vec<Argument>,
    #[serde(default)]
    pub game: Vec<Argument>,
}

#[derive(Debug, Clone, Deserialize)]
#[serde(untagged)]
pub enum Argument {
    Always(String),
    Conditional {
        /// Left out where the value always applies, as in `default-user-jvm`.
        #[serde(default)]
        rules: Vec<Rule>,
        value: OneOrMany,
    },
}

#[derive(Debug, Clone, Deserialize)]
#[serde(untagged)]
pub enum OneOrMany {
    One(String),
    Many(Vec<String>),
}

impl OneOrMany {
    fn as_slice(&self) -> &[String] {
        match self {
            Self::One(value) => std::slice::from_ref(value),
            Self::Many(values) => values,
        }
    }
}

impl Argument {
    /// The values that apply here. Empty when the rules exclude them.
    pub fn values(&self, platform: &Platform, features: Features) -> &[String] {
        match self {
            Self::Always(value) => std::slice::from_ref(value),
            Self::Conditional { rules, value } if rules::allowed(rules, platform, features) => value.as_slice(),
            Self::Conditional { .. } => &[],
        }
    }
}

#[derive(Debug, Clone, Deserialize)]
pub struct AssetIndexRef {
    pub id: String,
    pub sha1: String,
    pub size: u64,
    pub url: String,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct VersionDownloads {
    pub client: Option<Artifact>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct Artifact {
    /// Relative path in the libraries folder. Missing for the client jar.
    pub path: Option<String>,
    pub sha1: String,
    pub size: u64,
    pub url: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Deserialize)]
pub struct JavaVersion {
    pub component: String,
    #[serde(rename = "majorVersion")]
    pub major_version: u32,
}

#[derive(Debug, Clone, Deserialize)]
pub struct Library {
    /// Maven coordinates: `group:artifact:version` with an optional `:classifier`.
    pub name: String,
    #[serde(default)]
    pub downloads: LibraryDownloads,
    #[serde(default)]
    pub rules: Vec<Rule>,
    /// Native libraries in the form used before 1.19, which this launcher doesn't support.
    natives: Option<serde::de::IgnoredAny>,
}

#[derive(Debug, Clone, Default, Deserialize)]
pub struct LibraryDownloads {
    pub artifact: Option<Artifact>,
}

/// Everything one launch needs, for this computer: files to have, and arguments still containing
/// their `${placeholders}`.
#[derive(Debug, Clone)]
pub struct ResolvedVersion {
    /// Minecraft version id, such as `26.4.1`.
    pub version: String,
    /// The name the game shows: the version id, or Fabric's profile id.
    pub profile_name: String,
    pub kind: String,
    pub main_class: String,
    /// Mojang's recommended JVM flags. Empty when the version file has none.
    pub recommended_jvm_args: Vec<String>,
    pub jvm_args: Vec<Argument>,
    /// Extra JVM arguments from Fabric. No placeholders.
    pub loader_jvm_args: Vec<String>,
    pub game_args: Vec<Argument>,
    pub loader_game_args: Vec<String>,
    /// In class path order; the client jar comes last.
    pub class_path: Vec<RemoteFile>,
    pub asset_index: AssetIndexRef,
    pub java: JavaVersion,
}

/// `group:artifact` plus the classifier: two libraries with the same key are versions of one library.
fn library_key(name: &str) -> String {
    let mut parts = name.split(':');
    let group = parts.next().unwrap_or("");
    let artifact = parts.next().unwrap_or("");
    let _version = parts.next();
    match parts.next() {
        Some(classifier) => format!("{group}:{artifact}:{classifier}"),
        None => format!("{group}:{artifact}"),
    }
}

/// Pick what applies to this computer and merge in Fabric. Fabric's libraries come first and replace
/// Mojang's copy of the same library.
pub fn resolve(
    file: &VersionFile,
    fabric: Option<&FabricProfile>,
    data: &DataDir,
    platform: &Platform,
) -> Result<ResolvedVersion> {
    let unsupported = || {
        CoreError::Invalid(format!(
            "Minecraft {} uses an older file format that this launcher can't install. Pick 1.21.11 or newer.",
            file.id
        ))
    };
    let bad_path = |path: &str| CoreError::Parse {
        what: format!("the version file of {}", file.id),
        message: format!("it contains an unusable path: {path}"),
    };
    let arguments = file.arguments.as_ref().ok_or_else(unsupported)?;
    let asset_index = file.asset_index.clone().ok_or_else(unsupported)?;
    let client = file.downloads.client.as_ref().ok_or_else(unsupported)?;
    let java = file.java_version.clone().ok_or_else(unsupported)?;

    let mut class_path = Vec::with_capacity(file.libraries.len() + 8);
    let mut replaced = HashSet::new();
    if let Some(profile) = fabric {
        for library in &profile.libraries {
            replaced.insert(library_key(&library.name));
            class_path.push(library.to_file(&data.libraries_dir())?);
        }
    }
    for library in &file.libraries {
        if library.natives.is_some() {
            return Err(unsupported());
        }
        if !rules::allowed(&library.rules, platform, Features::default())
            || replaced.contains(&library_key(&library.name))
        {
            continue;
        }
        let artifact = library.downloads.artifact.as_ref().ok_or_else(unsupported)?;
        let path = artifact.path.as_deref().ok_or_else(unsupported)?;
        class_path.push(RemoteFile {
            url: artifact.url.clone(),
            path: safe_join(&data.libraries_dir(), path).ok_or_else(|| bad_path(path))?,
            sha1: artifact.sha1.clone(),
            size: Some(artifact.size),
            executable: false,
        });
    }
    let folder = folder_name(&file.id);
    class_path.push(RemoteFile {
        url: client.url.clone(),
        path: data.versions_dir().join(&folder).join(format!("{folder}.jar")),
        sha1: client.sha1.clone(),
        size: Some(client.size),
        executable: false,
    });

    let recommended_jvm_args = arguments
        .default_user_jvm
        .iter()
        .flat_map(|argument| argument.values(platform, Features::default()))
        .cloned()
        .collect();
    Ok(ResolvedVersion {
        version: file.id.clone(),
        profile_name: fabric.map_or_else(|| file.id.clone(), |profile| profile.id.clone()),
        kind: file.kind.clone(),
        main_class: fabric.map_or_else(|| file.main_class.clone(), |profile| profile.main_class.clone()),
        recommended_jvm_args,
        jvm_args: arguments.jvm.clone(),
        loader_jvm_args: fabric.map(|profile| profile.arguments.jvm.clone()).unwrap_or_default(),
        game_args: arguments.game.clone(),
        loader_game_args: fabric.map(|profile| profile.arguments.game.clone()).unwrap_or_default(),
        class_path,
        asset_index,
        java,
    })
}

/// The list of asset files in an asset index.
#[derive(Debug, Clone, Deserialize)]
pub struct AssetIndex {
    pub objects: std::collections::HashMap<String, AssetObject>,
    /// Set only for versions before 1.7.
    #[serde(default, rename = "virtual")]
    pub is_virtual: bool,
    #[serde(default)]
    pub map_to_resources: bool,
}

#[derive(Debug, Clone, Deserialize)]
pub struct AssetObject {
    pub hash: String,
    pub size: u64,
}

impl AssetIndex {
    /// The files to have in `assets/objects`, named by their hash. Each is listed once, even if
    /// several assets share it.
    pub fn files(&self, data: &DataDir, assets_url: &str) -> Result<Vec<RemoteFile>> {
        let objects = data.assets_dir().join("objects");
        let mut seen = HashSet::new();
        let mut files = Vec::with_capacity(self.objects.len());
        for object in self.objects.values() {
            let hash = object.hash.as_str();
            if hash.len() != 40 || !hash.bytes().all(|b| b.is_ascii_hexdigit()) {
                return Err(CoreError::Parse {
                    what: "the asset list".to_string(),
                    message: format!("{hash:?} is not a SHA-1 hash"),
                });
            }
            if seen.insert(hash) {
                files.push(RemoteFile {
                    url: format!("{assets_url}/{}/{hash}", &hash[..2]),
                    path: objects.join(&hash[..2]).join(hash),
                    sha1: hash.to_string(),
                    size: Some(object.size),
                    executable: false,
                });
            }
        }
        Ok(files)
    }
}

#[cfg(test)]
pub(crate) mod tests {
    use super::*;
    use crate::rules::tests::platform;
    use std::path::Path;

    /// A cut-down 26.4.1 version file: every argument form and library form the real one has.
    pub(crate) const VERSION: &str = include_str!("../tests/data/version-26.4.1-short.json");

    pub(crate) fn fabric_profile() -> FabricProfile {
        serde_json::from_str(
            r#"{
                "id": "fabric-loader-0.20.1-26.4.1",
                "mainClass": "net.fabricmc.loader.impl.launch.knot.KnotClient",
                "arguments": { "game": [], "jvm": ["-DFabricMcEmu= net.minecraft.client.main.Main "] },
                "libraries": [
                    { "name": "org.ow2.asm:asm:9.10.1", "url": "https://maven.fabricmc.net/",
                      "sha1": "ada2141c0cc52ee8f5c48cd5fa4ce0e794f22236", "size": 126151 },
                    { "name": "org.slf4j:slf4j-api:9.9.9", "url": "https://maven.fabricmc.net/",
                      "sha1": "1111111111111111111111111111111111111111" }
                ]
            }"#,
        )
        .unwrap()
    }

    fn names(resolved: &ResolvedVersion) -> Vec<String> {
        resolved.class_path.iter().map(|f| f.path.file_name().unwrap().to_string_lossy().into_owned()).collect()
    }

    #[test]
    fn picks_the_libraries_for_this_computer() {
        let file: VersionFile = serde_json::from_str(VERSION).unwrap();
        let data = DataDir::at("/data");
        let linux = resolve(&file, None, &data, &platform("linux", "x86_64", None)).unwrap();
        assert_eq!(
            names(&linux),
            ["lwjgl-3.4.3-mojang.jar", "lwjgl-3.4.3-mojang-natives-linux.jar", "slf4j-api-2.0.20.jar", "26.4.1.jar"]
        );
        assert_eq!(linux.profile_name, "26.4.1");
        assert_eq!(linux.main_class, "net.minecraft.client.main.Main");
        assert_eq!(linux.java, JavaVersion { component: "java-runtime-epsilon".into(), major_version: 25 });
        assert_eq!(linux.class_path[3].path, Path::new("/data/versions/26.4.1/26.4.1.jar"));

        let windows = resolve(&file, None, &data, &platform("windows", "x86_64", Some("10.0.26100"))).unwrap();
        assert!(names(&windows).contains(&"lwjgl-3.4.3-mojang-natives-windows.jar".to_string()));
        assert!(!names(&windows).iter().any(|name| name.contains("linux") || name.contains("macos")));
    }

    #[test]
    fn uses_mojangs_recommended_flags_for_the_system() {
        let file: VersionFile = serde_json::from_str(VERSION).unwrap();
        let data = DataDir::at("/data");
        let flags = |p: Platform| resolve(&file, None, &data, &p).unwrap().recommended_jvm_args;
        assert!(flags(platform("linux", "x86_64", None)).contains(&"-XX:+UseZGC".to_string()));
        let old_windows = flags(platform("windows", "x86_64", Some("10.0.9200")));
        assert!(old_windows.contains(&"-XX:+UseG1GC".to_string()) && !old_windows.contains(&"-XX:+UseZGC".to_string()));
    }

    #[test]
    fn fabric_libraries_come_first_and_replace_mojangs() {
        let file: VersionFile = serde_json::from_str(VERSION).unwrap();
        let data = DataDir::at("/data");
        let resolved = resolve(&file, Some(&fabric_profile()), &data, &platform("linux", "x86_64", None)).unwrap();
        assert_eq!(
            names(&resolved),
            [
                "asm-9.10.1.jar",
                "slf4j-api-9.9.9.jar",
                "lwjgl-3.4.3-mojang.jar",
                "lwjgl-3.4.3-mojang-natives-linux.jar",
                "26.4.1.jar"
            ]
        );
        assert_eq!(resolved.profile_name, "fabric-loader-0.20.1-26.4.1");
        assert_eq!(resolved.main_class, "net.fabricmc.loader.impl.launch.knot.KnotClient");
        assert_eq!(resolved.class_path[0].url, "https://maven.fabricmc.net/org/ow2/asm/asm/9.10.1/asm-9.10.1.jar");
        assert_eq!(resolved.version, "26.4.1");
    }

    #[test]
    fn old_version_files_are_refused_clearly() {
        let old = r#"{ "id": "1.12.2", "type": "release", "mainClass": "net.minecraft.client.main.Main",
                       "minecraftArguments": "--username ${auth_player_name}", "libraries": [] }"#;
        let file: VersionFile = serde_json::from_str(old).unwrap();
        let error = resolve(&file, None, &DataDir::at("/data"), &platform("linux", "x86_64", None)).unwrap_err();
        assert!(error.to_string().contains("1.21.11 or newer"), "{error}");
    }

    #[test]
    fn paths_that_leave_the_folder_are_refused() {
        let evil = VERSION.replace("org/slf4j/slf4j-api/2.0.20/slf4j-api-2.0.20.jar", "../../../.bashrc");
        assert_ne!(evil, VERSION);
        let file: VersionFile = serde_json::from_str(&evil).unwrap();
        assert!(resolve(&file, None, &DataDir::at("/data"), &platform("linux", "x86_64", None)).is_err());
    }

    #[test]
    fn asset_files_are_named_by_hash_and_listed_once() {
        let index: AssetIndex = serde_json::from_str(
            r#"{ "objects": {
                "icons/icon_16x16.png": { "hash": "5ff04807c356f1beed0b86ccf659b44b9983e3fa", "size": 781 },
                "icons/copy.png": { "hash": "5ff04807c356f1beed0b86ccf659b44b9983e3fa", "size": 781 }
            } }"#,
        )
        .unwrap();
        let files = index.files(&DataDir::at("/data"), "https://resources.example").unwrap();
        assert_eq!(files.len(), 1);
        assert_eq!(files[0].url, "https://resources.example/5f/5ff04807c356f1beed0b86ccf659b44b9983e3fa");
        assert_eq!(files[0].path, Path::new("/data/assets/objects/5f/5ff04807c356f1beed0b86ccf659b44b9983e3fa"));
        let bad: AssetIndex =
            serde_json::from_str(r#"{ "objects": { "x": { "hash": "../../x", "size": 1 } } }"#).unwrap();
        assert!(bad.files(&DataDir::at("/data"), "https://resources.example").is_err());
    }
}

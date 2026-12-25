//! Mojang's own Java runtimes. Each Minecraft version names the one it was tested with; the launcher
//! downloads it into its data folder, so players don't have to install Java.

use std::collections::{BTreeMap, HashMap};
use std::path::{Component, Path, PathBuf};
use std::time::Duration;

use potent_shared::paths::DataDir;
use serde::Deserialize;

use crate::downloads::RemoteFile;
use crate::endpoints::Endpoints;
use crate::error::{CoreError, Result};
use crate::fsutil::safe_join;
use crate::http::{Http, Request};
use crate::rules::Platform;
use crate::versions::folder_name;

/// The list of runtimes is looked at once a day. Offline, the saved copy is used.
const LIST_MAX_AGE: Duration = Duration::from_secs(24 * 3600);
/// A runtime's file list is fixed: its SHA-1 is in the list of runtimes.
const MANIFEST_MAX_AGE: Duration = Duration::from_secs(10 * 365 * 24 * 3600);

/// Platform name → component name → available builds.
type RuntimeList = HashMap<String, HashMap<String, Vec<RuntimeBuild>>>;

#[derive(Debug, Clone, Deserialize)]
struct RuntimeBuild {
    manifest: ManifestRef,
    version: BuildVersion,
}

#[derive(Debug, Clone, Deserialize)]
struct ManifestRef {
    sha1: String,
    url: String,
}

#[derive(Debug, Clone, Deserialize)]
struct BuildVersion {
    name: String,
}

#[derive(Debug, Clone, Deserialize)]
struct RuntimeManifest {
    files: BTreeMap<String, Entry>,
}

#[derive(Debug, Clone, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
enum Entry {
    Directory,
    File {
        #[serde(default)]
        executable: bool,
        downloads: EntryDownloads,
    },
    Link {
        target: String,
    },
}

#[derive(Debug, Clone, Deserialize)]
struct EntryDownloads {
    raw: RawDownload,
}

#[derive(Debug, Clone, Deserialize)]
struct RawDownload {
    sha1: String,
    size: u64,
    url: String,
}

/// A runtime to have on disk.
#[derive(Debug, Clone)]
pub struct RuntimePlan {
    /// Version such as `25.0.5.1-1`.
    pub version: String,
    /// `runtimes/<component>/<version>`. A new version gets a new folder, so a game that is still
    /// running never has its Java replaced underneath it.
    pub folder: PathBuf,
    /// The program that starts the game.
    pub java: PathBuf,
    pub files: Vec<RemoteFile>,
    folders: Vec<PathBuf>,
    /// Link location and target, as written in the manifest.
    links: Vec<(PathBuf, String)>,
}

/// Find the runtime for a component. `None` when Mojang has no runtime for this kind of computer.
pub async fn plan(
    http: &Http,
    endpoints: &Endpoints,
    data: &DataDir,
    platform: &Platform,
    component: &str,
) -> Result<Option<RuntimePlan>> {
    let Some(platform_key) = platform.java_runtime_key() else { return Ok(None) };
    let list: RuntimeList = http
        .get_json(Request {
            url: &endpoints.java_runtimes,
            cache_name: "java_runtimes.json",
            max_age: LIST_MAX_AGE,
            sha1: None,
            refresh: false,
        })
        .await?
        .data;
    let Some(build) = list.get(platform_key).and_then(|components| components.get(component)?.first()) else {
        return Ok(None);
    };
    let sha1 = build.manifest.sha1.to_ascii_lowercase();
    if sha1.len() != 40 || !sha1.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err(CoreError::Parse {
            what: "Mojang's list of Java runtimes".to_string(),
            message: format!("{sha1:?} is not a SHA-1 hash"),
        });
    }
    let manifest: RuntimeManifest = http
        .get_json(Request {
            url: &build.manifest.url,
            cache_name: &format!("java/{sha1}.json"),
            max_age: MANIFEST_MAX_AGE,
            sha1: Some(&sha1),
            refresh: false,
        })
        .await?
        .data;
    let folder = data.runtimes_dir().join(folder_name(component)).join(folder_name(&build.version.name));
    layout(&manifest, &build.version.name, folder, platform).map(Some)
}

fn layout(manifest: &RuntimeManifest, version: &str, folder: PathBuf, platform: &Platform) -> Result<RuntimePlan> {
    let unusable = |path: &str| CoreError::Parse {
        what: "Mojang's Java runtime list".to_string(),
        message: format!("it contains an unusable path: {path}"),
    };
    let (mut files, mut folders, mut links) = (Vec::new(), Vec::new(), Vec::new());
    for (name, entry) in &manifest.files {
        let path = safe_join(&folder, name).ok_or_else(|| unusable(name))?;
        match entry {
            Entry::Directory => folders.push(path),
            Entry::File { executable, downloads } => files.push(RemoteFile {
                url: downloads.raw.url.clone(),
                path,
                sha1: downloads.raw.sha1.clone(),
                size: Some(downloads.raw.size),
                executable: *executable,
            }),
            Entry::Link { target } => {
                if !stays_inside(name, target) {
                    return Err(unusable(target));
                }
                links.push((path, target.clone()));
            }
        }
    }
    let program = match platform.os {
        // `javaw` is the same program without a console window.
        "windows" => "bin/javaw.exe",
        "osx" => "jre.bundle/Contents/Home/bin/java",
        _ => "bin/java",
    };
    let java = safe_join(&folder, program).ok_or_else(|| unusable(program))?;
    if !files.iter().any(|file| file.path == java) {
        return Err(CoreError::Invalid(format!("Mojang's Java {version} for this system has no {program}.")));
    }
    Ok(RuntimePlan { version: version.to_string(), folder, java, files, folders, links })
}

/// Whether a link at `name` pointing to `target` still points into the runtime's own folder.
fn stays_inside(name: &str, target: &str) -> bool {
    let mut depth = name.split('/').count() as i64 - 1;
    for part in Path::new(target).components() {
        match part {
            Component::Normal(_) => depth += 1,
            Component::ParentDir => depth -= 1,
            Component::CurDir => {}
            Component::RootDir | Component::Prefix(_) => return false,
        }
        if depth < 0 {
            return false;
        }
    }
    true
}

impl RuntimePlan {
    /// Create the empty folders and links. The files themselves are downloaded separately.
    pub fn finish(&self) -> Result<()> {
        for folder in &self.folders {
            std::fs::create_dir_all(folder).map_err(|e| CoreError::io(folder, e))?;
        }
        for (path, target) in &self.links {
            make_link(path, target).map_err(|e| CoreError::io(path, e))?;
        }
        Ok(())
    }
}

#[cfg(unix)]
fn make_link(path: &Path, target: &str) -> std::io::Result<()> {
    if std::fs::read_link(path).is_ok_and(|current| current == Path::new(target)) {
        return Ok(());
    }
    if let Some(folder) = path.parent() {
        std::fs::create_dir_all(folder)?;
    }
    if path.symlink_metadata().is_ok() {
        std::fs::remove_file(path)?;
    }
    std::os::unix::fs::symlink(target, path)
}

/// Mojang's Windows runtimes have no links. If one ever does, a copy works the same way.
#[cfg(not(unix))]
fn make_link(path: &Path, target: &str) -> std::io::Result<()> {
    if let Some(folder) = path.parent() {
        std::fs::create_dir_all(folder)?;
        std::fs::copy(folder.join(target), path)?;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::rules::tests::platform;

    const MANIFEST: &str = r#"{ "files": {
        "bin": { "type": "directory" },
        "bin/java": { "type": "file", "executable": true, "downloads": {
            "lzma": { "sha1": "ef1119577cc202e8cb21b3f74846f21a0d36614b", "size": 2678, "url": "https://x/java.lzma" },
            "raw": { "sha1": "686bcb8435ffd8fef96ffcb84c4e1031ef6ac1bf", "size": 12328, "url": "https://x/java" } } },
        "legal/java.base/LICENSE": { "type": "file", "executable": false, "downloads": {
            "raw": { "sha1": "1111111111111111111111111111111111111111", "size": 3, "url": "https://x/LICENSE" } } },
        "legal/java.compiler/LICENSE": { "type": "link", "target": "../java.base/LICENSE" }
    } }"#;

    fn plan_from(manifest: &str, folder: PathBuf) -> Result<RuntimePlan> {
        layout(&serde_json::from_str(manifest).unwrap(), "25.0.5.1-1", folder, &platform("linux", "x86_64", None))
    }

    #[test]
    fn reads_files_folders_and_links() {
        let plan = plan_from(MANIFEST, PathBuf::from("/rt")).unwrap();
        assert_eq!(plan.java, Path::new("/rt/bin/java"));
        assert_eq!(plan.files.len(), 2);
        assert!(plan.files.iter().find(|f| f.path == plan.java).unwrap().executable);
        assert_eq!(
            plan.links,
            [(PathBuf::from("/rt/legal/java.compiler/LICENSE"), "../java.base/LICENSE".to_string())]
        );
    }

    #[test]
    fn links_and_paths_may_not_leave_the_runtime() {
        for (from, to) in [("../java.base/LICENSE", "../../../.bashrc"), ("../java.base/LICENSE", "/etc/passwd")] {
            assert!(plan_from(&MANIFEST.replace(from, to), PathBuf::from("/rt")).is_err(), "{to}");
        }
        assert!(
            plan_from(&MANIFEST.replace("legal/java.base/LICENSE\"", "../LICENSE\""), PathBuf::from("/rt")).is_err()
        );
    }

    #[test]
    fn a_runtime_without_java_is_refused() {
        assert!(plan_from(&MANIFEST.replace("bin/java\"", "bin/other\""), PathBuf::from("/rt")).is_err());
    }

    #[cfg(unix)]
    #[test]
    fn links_are_created_and_replaced() {
        let dir = tempfile::tempdir().unwrap();
        let plan = plan_from(MANIFEST, dir.path().to_path_buf()).unwrap();
        let real = dir.path().join("legal/java.base/LICENSE");
        std::fs::create_dir_all(real.parent().unwrap()).unwrap();
        std::fs::write(&real, b"ok!").unwrap();
        plan.finish().unwrap();
        let link = dir.path().join("legal/java.compiler/LICENSE");
        assert_eq!(std::fs::read(&link).unwrap(), b"ok!");
        std::fs::remove_file(&link).unwrap();
        std::os::unix::fs::symlink("elsewhere", &link).unwrap();
        plan.finish().unwrap();
        assert_eq!(std::fs::read(&link).unwrap(), b"ok!");
    }
}

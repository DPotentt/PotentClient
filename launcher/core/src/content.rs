//! What the player adds to an instance: Fabric mods, resource packs and shader packs. Each is one file in a folder of the
//! game. Switched off, it has a different ending, which the game and Fabric ignore.

use std::collections::BTreeMap;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::sync::{Mutex, PoisonError};

use potent_shared::paths::DataDir;
use serde::{Deserialize, Serialize};

use crate::error::{CoreError, Result};
use crate::fsutil;
use crate::versions::folder_name;

const OFF: &str = ".disabled";
/// `fabric.mod.json` and `pack.mcmeta` are small. A larger one isn't what it says.
const MAX_ABOUT_BYTES: u64 = 512 * 1024;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Kind {
    Mod,
    ResourcePack,
    Shader,
}

impl Kind {
    pub const ALL: [Kind; 3] = [Kind::Mod, Kind::ResourcePack, Kind::Shader];

    pub(crate) fn ending(self) -> &'static str {
        match self {
            Kind::Mod => ".jar",
            Kind::ResourcePack | Kind::Shader => ".zip",
        }
    }

    /// Below the game's folder, with `/`.
    fn folder(self, version: &str) -> String {
        match self {
            Kind::Mod => format!("mods/{}", folder_name(version)),
            Kind::ResourcePack => "resourcepacks".to_string(),
            Kind::Shader => "shaderpacks".to_string(),
        }
    }
}

/// Where a file came from, if the launcher downloaded it.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Source {
    pub project_id: String,
    pub version_id: String,
    pub version_number: String,
    pub title: String,
    pub icon_url: Option<String>,
    /// When this version came out, as Modrinth writes it. Not there for downloads from before 2026-12-25.
    #[serde(default)]
    pub published: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct Item {
    pub kind: Kind,
    /// Its file name, without the ending of one that is switched off.
    pub file: String,
    pub enabled: bool,
    pub name: String,
    pub version: Option<String>,
    pub description: Option<String>,
    pub size_bytes: u64,
    pub source: Option<Source>,
}

/// The contents of one instance.
#[derive(Debug)]
pub struct Content<'a> {
    data: DataDir,
    version: &'a str,
}

/// The list of sources is read, changed and written again by one at a time.
static SOURCES: Mutex<()> = Mutex::new(());

impl<'a> Content<'a> {
    /// `data` with the game folder of the instance, and its Minecraft version.
    pub fn new(data: DataDir, version: &'a str) -> Self {
        Self { data, version }
    }

    pub fn folder(&self, kind: Kind) -> PathBuf {
        kind.folder(self.version).split('/').fold(self.data.game_dir(), |path, part| path.join(part))
    }

    fn sources_file(&self) -> PathBuf {
        self.data.game_dir().join("potent-content.json")
    }

    /// By path below the game's folder.
    fn sources(&self) -> BTreeMap<String, Source> {
        let saved = std::fs::read(self.sources_file()).ok();
        saved.and_then(|bytes| serde_json::from_slice(&bytes).ok()).unwrap_or_default()
    }

    fn change_sources(&self, change: impl FnOnce(&mut BTreeMap<String, Source>)) -> Result<()> {
        let _one = SOURCES.lock().unwrap_or_else(PoisonError::into_inner);
        let mut sources = self.sources();
        change(&mut sources);
        let path = self.sources_file();
        let json = serde_json::to_vec_pretty(&sources)
            .map_err(|e| CoreError::Invalid(format!("The list of downloads can't be saved: {e}")))?;
        fsutil::write_atomic(&path, &json).map_err(|e| CoreError::io(&path, e))
    }

    fn key(&self, kind: Kind, file: &str) -> String {
        format!("{}/{file}", kind.folder(self.version))
    }

    /// Everything that is there, by name.
    pub fn list(&self) -> Vec<Item> {
        let mut sources = self.sources();
        let mut items = Vec::new();
        for kind in Kind::ALL {
            for entry in std::fs::read_dir(self.folder(kind)).into_iter().flatten().flatten() {
                let name = entry.file_name().to_string_lossy().into_owned();
                let (file, enabled) = match name.strip_suffix(OFF) {
                    Some(file) => (file.to_string(), false),
                    None => (name, true),
                };
                let Ok(meta) = std::fs::metadata(entry.path()) else { continue };
                if !meta.is_file() || !file.to_ascii_lowercase().ends_with(kind.ending()) {
                    continue;
                }
                let about = about(kind, &entry.path());
                let source = sources.remove(&self.key(kind, &file));
                let title = source.as_ref().map(|source| source.title.clone());
                let stem = file[..file.len() - kind.ending().len()].to_string();
                items.push(Item {
                    kind,
                    enabled,
                    name: title.or(about.name).unwrap_or(stem),
                    version: about.version.or(source.as_ref().map(|source| source.version_number.clone())),
                    description: about.description,
                    size_bytes: meta.len(),
                    source,
                    file,
                });
            }
        }
        items.sort_by_key(|item| (item.name.to_lowercase(), item.file.clone()));
        items
    }

    /// Where a file is and whether it is switched on. The name comes from the interface, so it must not lead elsewhere.
    fn find(&self, kind: Kind, file: &str) -> Result<(PathBuf, bool)> {
        let gone = || CoreError::Invalid(format!("{file} isn't there any more."));
        let on = fsutil::safe_join(&self.folder(kind), file).filter(|_| !file.contains('/')).ok_or_else(gone)?;
        let off = with_off(&on);
        match (on.is_file(), off.is_file()) {
            (true, _) => Ok((on, true)),
            (false, true) => Ok((off, false)),
            (false, false) => Err(gone()),
        }
    }

    pub fn set_enabled(&self, kind: Kind, file: &str, enabled: bool) -> Result<()> {
        let (path, is_enabled) = self.find(kind, file)?;
        if is_enabled == enabled {
            return Ok(());
        }
        let target = if enabled { self.folder(kind).join(file) } else { with_off(&path) };
        std::fs::rename(&path, target).map_err(|e| CoreError::io(&path, e))
    }

    /// Put a file into the trash.
    pub fn remove(&self, kind: Kind, file: &str) -> Result<()> {
        let (path, _) = self.find(kind, file)?;
        fsutil::move_to_trash(&path)?;
        self.change_sources(|sources| {
            sources.remove(&self.key(kind, file));
        })
    }

    /// The downloaded file of a project, if there is one.
    pub fn from_project(&self, kind: Kind, project_id: &str) -> Option<(String, Source)> {
        let folder = format!("{}/", kind.folder(self.version));
        self.sources().into_iter().find_map(|(path, source)| {
            let file = path.strip_prefix(&folder)?;
            let is_there = source.project_id == project_id && self.find(kind, file).is_ok();
            is_there.then(|| (file.to_string(), source))
        })
    }

    /// Where a file is, whether it is switched on or not.
    pub fn path(&self, kind: Kind, file: &str) -> Result<PathBuf> {
        Ok(self.find(kind, file)?.0)
    }

    /// Note where files came from that the player has put there without the launcher.
    pub fn recognize(&self, found: Vec<(Kind, String, Source)>) -> Result<()> {
        self.change_sources(|sources| {
            sources.extend(found.into_iter().map(|(kind, file, source)| (self.key(kind, &file), source)));
        })
    }

    /// Note a finished download, and throw away the older files of the same project that it takes the place of.
    pub fn add(&self, kind: Kind, file: &str, source: Source) -> Result<()> {
        let folder = format!("{}/", kind.folder(self.version));
        let sources = self.sources();
        let same_project = sources.iter().filter(|(_, other)| other.project_id == source.project_id);
        let mut were_on = Vec::new();
        for old in same_project.filter_map(|(path, _)| path.strip_prefix(&folder)) {
            let Ok((path, enabled)) = self.find(kind, old) else { continue };
            were_on.push(enabled);
            // The download has already written over one with the same name.
            if old != file || !enabled {
                fsutil::move_to_trash(&path).or_else(|e| {
                    tracing::warn!("{e}");
                    std::fs::remove_file(&path).map_err(|e| CoreError::io(&path, e))
                })?;
            }
        }
        if !were_on.is_empty() && !were_on.contains(&true) {
            self.set_enabled(kind, file, false)?;
        }
        self.change_sources(|sources| {
            sources.retain(|path, other| other.project_id != source.project_id || !path.starts_with(&folder));
            sources.insert(self.key(kind, file), source);
        })
    }
}

fn with_off(path: &Path) -> PathBuf {
    let mut name = path.as_os_str().to_os_string();
    name.push(OFF);
    PathBuf::from(name)
}

#[derive(Default)]
struct About {
    name: Option<String>,
    version: Option<String>,
    description: Option<String>,
}

/// What a file says about itself. Nothing if it can't be read: the game may still like it.
fn about(kind: Kind, path: &Path) -> About {
    let entry = match kind {
        Kind::Mod => "fabric.mod.json",
        Kind::ResourcePack => "pack.mcmeta",
        Kind::Shader => return About::default(),
    };
    let read = || {
        let mut archive = zip::ZipArchive::new(std::fs::File::open(path).ok()?).ok()?;
        let mut text = String::new();
        archive.by_name(entry).ok()?.take(MAX_ABOUT_BYTES).read_to_string(&mut text).ok()?;
        // Many mods have line breaks inside their texts, which Fabric allows and JSON doesn't.
        let text = text.trim_start_matches('\u{feff}').replace(['\n', '\r', '\t'], " ");
        serde_json::from_str::<serde_json::Value>(&text).ok()
    };
    let Some(about) = read() else { return About::default() };
    let text = |value: &serde_json::Value| value.as_str().map(str::trim).filter(|t| !t.is_empty()).map(str::to_string);
    match kind {
        Kind::Mod => About {
            name: text(&about["name"]).or(text(&about["id"])),
            version: text(&about["version"]).filter(|version| !version.contains("${")),
            description: text(&about["description"]),
        },
        _ => About { description: text(&about["pack"]["description"]), ..About::default() },
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    fn archive(path: &Path, entry: &str, text: &str) {
        std::fs::create_dir_all(path.parent().unwrap()).unwrap();
        let mut zip = zip::ZipWriter::new(std::fs::File::create(path).unwrap());
        zip.start_file(entry, zip::write::SimpleFileOptions::default()).unwrap();
        zip.write_all(text.as_bytes()).unwrap();
        zip.finish().unwrap();
    }

    fn source(project: &str, version: &str) -> Source {
        Source {
            project_id: project.to_string(),
            version_id: version.to_string(),
            version_number: version.to_string(),
            title: format!("The {project}"),
            icon_url: None,
            published: None,
        }
    }

    #[test]
    fn lists_what_the_files_say() {
        let folder = tempfile::tempdir().unwrap();
        let content = Content::new(DataDir::at(folder.path()), "26.4.1");
        assert!(content.list().is_empty());
        let mods = content.folder(Kind::Mod);
        assert!(mods.ends_with("instances/default/mods/26.4.1"));
        let text = "{ \"id\": \"zoom\", \"name\": \"Zoom\", \"version\": \"1.2\", \"description\": \"Zooms\nin\" }";
        archive(&mods.join("zoom.jar"), "fabric.mod.json", text);
        std::fs::write(mods.join("broken.jar.disabled"), b"no archive").unwrap();
        std::fs::write(mods.join("notes.txt"), b"not a mod").unwrap();
        let packs = content.folder(Kind::ResourcePack);
        archive(&packs.join("Nice.zip"), "pack.mcmeta", r#"{ "pack": { "description": "Nice blocks" } }"#);

        let list = content.list();
        let short: Vec<_> = list.iter().map(|i| (i.name.as_str(), i.kind, i.enabled, i.version.as_deref())).collect();
        assert_eq!(
            short,
            [
                ("broken", Kind::Mod, false, None),
                ("Nice", Kind::ResourcePack, true, None),
                ("Zoom", Kind::Mod, true, Some("1.2")),
            ]
        );
        assert_eq!(list[1].description.as_deref(), Some("Nice blocks"));
        assert_eq!(list[2].description.as_deref(), Some("Zooms in"));
    }

    #[test]
    fn switches_off_and_on_and_removes() {
        let folder = tempfile::tempdir().unwrap();
        let content = Content::new(DataDir::at(folder.path()), "26.4.1");
        let mods = content.folder(Kind::Mod);
        std::fs::create_dir_all(&mods).unwrap();
        std::fs::write(mods.join("a.jar"), b"a").unwrap();
        content.set_enabled(Kind::Mod, "a.jar", false).unwrap();
        content.set_enabled(Kind::Mod, "a.jar", false).unwrap();
        assert!(mods.join("a.jar.disabled").exists() && !mods.join("a.jar").exists());
        assert!(!content.list()[0].enabled);
        content.set_enabled(Kind::Mod, "a.jar", true).unwrap();
        assert!(mods.join("a.jar").exists());

        std::fs::write(folder.path().join("instances/default/options.txt"), b"mine").unwrap();
        for elsewhere in ["../../options.txt", "/etc/passwd", "..", "", "b.jar"] {
            assert!(content.remove(Kind::Mod, elsewhere).is_err(), "{elsewhere}");
        }
        content.remove(Kind::Mod, "a.jar").unwrap();
        assert!(content.list().is_empty());
    }

    #[test]
    fn a_newer_download_takes_the_place_of_the_old_one() {
        let folder = tempfile::tempdir().unwrap();
        let content = Content::new(DataDir::at(folder.path()), "26.4.1");
        let mods = content.folder(Kind::Mod);
        std::fs::create_dir_all(&mods).unwrap();
        let download = |file: &str, version: &str| {
            std::fs::write(mods.join(file), version).unwrap();
            content.add(Kind::Mod, file, source("map", version)).unwrap();
        };
        download("map-1.jar", "1");
        std::fs::write(mods.join("other.jar"), b"mine").unwrap();
        // One that is switched off stays off.
        content.set_enabled(Kind::Mod, "map-1.jar", false).unwrap();
        download("map-2.jar", "2");
        let list = content.list();
        let short: Vec<_> = list.iter().map(|item| (item.file.as_str(), item.enabled)).collect();
        assert_eq!(short, [("other.jar", true), ("map-2.jar", false)]);
        assert_eq!(content.from_project(Kind::Mod, "map").unwrap().1.version_id, "2");
        // The same file again.
        content.set_enabled(Kind::Mod, "map-2.jar", true).unwrap();
        download("map-2.jar", "2");
        assert_eq!(content.list().len(), 2);
        // Another Minecraft version has its own mods.
        assert!(Content::new(DataDir::at(folder.path()), "26.3").from_project(Kind::Mod, "map").is_none());
        std::fs::remove_file(mods.join("map-2.jar")).unwrap();
        assert!(content.from_project(Kind::Mod, "map").is_none(), "the player deleted it");
    }
}

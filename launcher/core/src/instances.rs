//! Instances: what the player starts. Each has a name, a Minecraft version, its own memory and its own game folder
//! with worlds, mods and resource packs.
//!
//! Before there were instances, all versions shared one game folder. The first start makes an instance of every
//! installed version. They go on sharing that folder, so that nothing has to be moved or can get lost.

use std::collections::HashSet;
use std::sync::{Mutex, MutexGuard, PoisonError};

use potent_shared::paths::{DEFAULT_GAME_FOLDER, DataDir};
use potent_shared::settings::{DisplaySettings, Loader, MemoryMode, Settings};
use serde::{Deserialize, Serialize};

use crate::client_mod::ClientMod;
use crate::error::{CoreError, Result};
use crate::fsutil;
use crate::install::InstallRecord;
use crate::versions::folder_name;

const MAX_NAME: usize = 48;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Instance {
    /// Never changes, also when the name does.
    pub id: String,
    /// Its game folder inside `instances`.
    pub folder: String,
    #[serde(flatten)]
    pub choices: Choices,
    /// Unix seconds.
    #[serde(default)]
    pub created_at: u64,
    #[serde(default)]
    pub last_played: Option<u64>,
    #[serde(default)]
    pub seconds_played: u64,
    /// When the last counted game had started, so that two open launchers don't count it twice.
    #[serde(default)]
    pub last_counted: u64,
}

/// What the player chooses for an instance.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Choices {
    pub name: String,
    pub version: String,
    #[serde(default)]
    pub loader: Loader,
    /// Play with the Potent Client mod, in the versions it supports. Only with Fabric.
    #[serde(default = "yes")]
    pub client_mod: bool,
    /// Maximum Java heap in MiB. `None` is what the launcher's settings say, as is the next one.
    #[serde(default)]
    pub memory_mb: Option<u32>,
    #[serde(default)]
    pub window: Option<DisplaySettings>,
}

fn yes() -> bool {
    true
}

impl Choices {
    /// The launcher's settings with what this instance has of its own.
    pub fn apply(&self, settings: &Settings) -> Settings {
        let mut settings = settings.clone();
        settings.game.version = Some(self.version.clone());
        settings.game.loader = self.loader;
        settings.game.client_mod = self.client_mod;
        if let Some(memory_mb) = self.memory_mb {
            settings.memory.mode = MemoryMode::Manual;
            settings.memory.max_mb = memory_mb;
        }
        if let Some(window) = &self.window {
            settings.display = window.clone();
        }
        settings
    }

    fn check(mut self, total_memory_mb: Option<u64>) -> Result<Self> {
        self.name = self.name.trim().to_string();
        if self.name.is_empty() || self.name.chars().any(char::is_control) {
            return Err(CoreError::Invalid("Give the instance a name.".to_string()));
        }
        if self.name.chars().count() > MAX_NAME {
            return Err(CoreError::Invalid(format!("Use a name with at most {MAX_NAME} characters.")));
        }
        // Only what the instance brings along can be wrong here.
        match self.apply(&Settings::default()).validate(total_memory_mb).into_iter().next() {
            Some(issue) => Err(CoreError::Invalid(issue.message)),
            None => Ok(self),
        }
    }
}

/// The list in `instances.json`. Another open launcher may change it too, so it is read again before every change.
#[derive(Debug)]
pub struct Instances {
    data: DataDir,
    list: Mutex<Vec<Instance>>,
}

impl Instances {
    /// `adopt` makes the first list. The text is a message for the player.
    pub fn load(data: DataDir, adopt: impl FnOnce() -> Vec<Instance>) -> (Self, Option<String>) {
        let mut notice = None;
        let list = match read(&data) {
            Read::List(list) => list,
            other => {
                if matches!(other, Read::Damaged)
                    && let Some(kept) = fsutil::set_aside(&data.instances_file())
                {
                    notice = Some(format!(
                        "The list of your instances could not be read, so it was made anew. Your worlds and mods are \
                         still in the folder \"instances\", and the old list was kept as {kept}."
                    ));
                }
                let list = adopt();
                if let Err(e) = write(&data, &list) {
                    tracing::warn!("the first instances can't be saved: {e}");
                }
                list
            }
        };
        (Self { data, list: Mutex::new(list) }, notice)
    }

    fn lock(&self) -> MutexGuard<'_, Vec<Instance>> {
        self.list.lock().unwrap_or_else(PoisonError::into_inner)
    }

    pub fn list(&self) -> Vec<Instance> {
        self.lock().clone()
    }

    pub fn find(&self, id: &str) -> Result<Instance> {
        let found = self.lock().iter().find(|instance| instance.id == id).cloned();
        found.ok_or_else(|| CoreError::Invalid("That instance doesn't exist any more.".to_string()))
    }

    /// Change the list and save it. If saving fails, everything stays as it was.
    fn change<T>(&self, change: impl FnOnce(&mut Vec<Instance>) -> Result<T>) -> Result<T> {
        let mut list = self.lock();
        if let Read::List(newest) = read(&self.data) {
            *list = newest;
        }
        let mut next = list.clone();
        let result = change(&mut next)?;
        write(&self.data, &next)?;
        *list = next;
        Ok(result)
    }

    pub fn create(&self, choices: Choices, total_memory_mb: Option<u64>) -> Result<Instance> {
        let choices = choices.check(total_memory_mb)?;
        self.change(|list| {
            // Also not a folder that is left from an older instance: its worlds would turn up in the new one.
            let base = folder_name(&choices.name).trim_end_matches(['.', '_']).to_ascii_lowercase();
            let base = if base.is_empty() || base == DEFAULT_GAME_FOLDER { "instance".to_string() } else { base };
            let is_free = |name: &String| {
                !list.iter().any(|other| other.id == *name || other.folder == *name)
                    && !self.data.instances_dir().join(name).exists()
            };
            let id = std::iter::once(base.clone())
                .chain((2..).map(|number| format!("{base}-{number}")))
                .find(is_free)
                .expect("numbers don't run out");
            let instance = Instance::new(id.clone(), id, choices);
            let folder = self.data.with_game_folder(&instance.folder).game_dir();
            std::fs::create_dir_all(&folder).map_err(|e| CoreError::io(&folder, e))?;
            list.push(instance.clone());
            Ok(instance)
        })
    }

    pub fn edit(&self, id: &str, choices: Choices, total_memory_mb: Option<u64>) -> Result<Instance> {
        let choices = choices.check(total_memory_mb)?;
        self.change_one(id, |instance| instance.choices = choices)
    }

    fn change_one(&self, id: &str, change: impl FnOnce(&mut Instance)) -> Result<Instance> {
        self.change(|list| {
            let instance = list.iter_mut().find(|instance| instance.id == id);
            let instance =
                instance.ok_or_else(|| CoreError::Invalid("That instance doesn't exist any more.".to_string()))?;
            change(instance);
            Ok(instance.clone())
        })
    }

    /// Whether another instance plays in the same folder.
    pub fn shares_folder(&self, id: &str) -> bool {
        let list = self.lock();
        let Some(folder) = list.iter().find(|instance| instance.id == id).map(|instance| &instance.folder) else {
            return false;
        };
        list.iter().any(|other| other.id != id && other.folder == *folder)
    }

    /// Take an instance off the list and put its folder into the trash, unless another instance needs that.
    pub fn remove(&self, id: &str) -> Result<()> {
        let instance = self.find(id)?;
        let folder = self.data.with_game_folder(&instance.folder).game_dir();
        if !self.shares_folder(id) && folder.exists() {
            fsutil::move_to_trash(&folder)?;
        }
        self.change(|list| {
            list.retain(|instance| instance.id != id);
            Ok(())
        })
    }

    pub fn started(&self, id: &str) {
        self.note(self.change_one(id, |instance| instance.last_played = Some(fsutil::unix_now())));
    }

    /// Count a game that has ended.
    pub fn played(&self, id: &str, started_at: u64, seconds: u64) {
        self.note(self.change_one(id, |instance| {
            if instance.last_counted != started_at {
                instance.last_counted = started_at;
                instance.seconds_played += seconds;
            }
        }));
    }

    fn note(&self, result: Result<Instance>) {
        if let Err(e) = result {
            tracing::warn!("the playing time isn't counted: {e}");
        }
    }
}

impl Instance {
    fn new(id: String, folder: String, choices: Choices) -> Self {
        let created_at = fsutil::unix_now();
        Self { id, folder, choices, created_at, last_played: None, seconds_played: 0, last_counted: 0 }
    }
}

enum Read {
    List(Vec<Instance>),
    Missing,
    Damaged,
}

fn read(data: &DataDir) -> Read {
    let bytes = match std::fs::read(data.instances_file()) {
        Ok(bytes) => bytes,
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Read::Missing,
        Err(e) => {
            tracing::warn!("{} can't be read: {e}", data.instances_file().display());
            return Read::Damaged;
        }
    };
    match serde_json::from_slice::<Vec<Instance>>(&bytes) {
        Ok(mut list) => {
            let mut seen = HashSet::new();
            // A folder name in this file must not lead anywhere else.
            list.retain(|one| folder_name(&one.folder) == one.folder && seen.insert(one.id.clone()));
            Read::List(list)
        }
        Err(e) => {
            tracing::warn!("{} can't be understood: {e}", data.instances_file().display());
            Read::Damaged
        }
    }
}

fn write(data: &DataDir, list: &[Instance]) -> Result<()> {
    let path = data.instances_file();
    let json = serde_json::to_vec_pretty(list)
        .map_err(|e| CoreError::Invalid(format!("The instances can't be saved: {e}")))?;
    fsutil::write_atomic(&path, &json).map_err(|e| CoreError::io(&path, e))
}

/// The first instances: one of every installed version, in the folder they have shared so far. On a new computer it is
/// one with the newest version that the client mod is made for.
pub fn first(installed: &[InstallRecord], settings: &Settings, client_mods: &[ClientMod]) -> Vec<Instance> {
    let game = &settings.game;
    let instance = |id: String, version: &str, loader| {
        let name = format!("Minecraft {version}");
        let version = version.to_string();
        let client_mod = game.client_mod;
        let choices = Choices { name, version, loader, client_mod, memory_mb: None, window: None };
        Instance::new(id, DEFAULT_GAME_FOLDER.to_string(), choices)
    };
    if installed.is_empty() {
        let newest = client_mods.last().and_then(|client_mod| client_mod.minecraft.last()).map(|v| v.to_string());
        let version = game.version.clone().or(newest);
        return version
            .map(|version| instance(DEFAULT_GAME_FOLDER.into(), &version, game.loader))
            .into_iter()
            .collect();
    }
    let mut list = Vec::new();
    for record in installed {
        let id = match list.len() {
            0 => DEFAULT_GAME_FOLDER.to_string(),
            _ => format!("{DEFAULT_GAME_FOLDER}-{}", folder_name(&record.version)),
        };
        let loader = if record.fabric_loader.is_some() { game.loader } else { Loader::Vanilla };
        let mut adopted = instance(id, &record.version, loader);
        adopted.last_played = record.last_played;
        adopted.created_at = record.installed_at;
        list.push(adopted);
    }
    list
}

#[cfg(test)]
mod tests {
    use super::*;

    fn data() -> (tempfile::TempDir, DataDir) {
        let folder = tempfile::tempdir().unwrap();
        let data = DataDir::at(folder.path());
        (folder, data)
    }

    fn choices(name: &str) -> Choices {
        let (name, version) = (name.to_string(), "26.4.1".to_string());
        Choices { name, version, loader: Loader::Fabric, client_mod: true, memory_mb: None, window: None }
    }

    fn record(version: &str, fabric: bool, last_played: u64) -> InstallRecord {
        InstallRecord {
            version: version.to_string(),
            kind: "release".to_string(),
            fabric_loader: fabric.then(|| "0.20.1".to_string()),
            complete: true,
            installed_at: 5,
            last_played: Some(last_played),
            size_bytes: 1,
            java_runtime: None,
        }
    }

    #[test]
    fn installed_versions_become_instances_and_keep_their_folder() {
        let (_folder, data) = data();
        let world = data.game_dir().join("saves/World/level.dat");
        std::fs::create_dir_all(world.parent().unwrap()).unwrap();
        std::fs::write(&world, b"a world").unwrap();
        let installed = [record("26.4.1", true, 90), record("1.21.11", false, 80)];
        let (instances, notice) = Instances::load(data.clone(), || first(&installed, &Settings::default(), &[]));
        assert_eq!(notice, None);
        let list = instances.list();
        let about = |i: &Instance| (i.id.clone(), i.choices.version.clone(), i.choices.loader, i.last_played);
        assert_eq!(about(&list[0]), ("default".to_string(), "26.4.1".to_string(), Loader::Fabric, Some(90)));
        assert_eq!(about(&list[1]), ("default-1.21.11".to_string(), "1.21.11".to_string(), Loader::Vanilla, Some(80)));

        // Removing one of them leaves what the other one needs.
        assert!(instances.shares_folder("default"));
        instances.remove("default").unwrap();
        assert!(world.exists());
        assert!(!instances.shares_folder("default-1.21.11"));

        // Only the first start does this, even if the list is empty later.
        instances
            .change(|list| {
                list.clear();
                Ok(())
            })
            .unwrap();
        let (again, _) = Instances::load(data, || unreachable!());
        assert!(again.list().is_empty());
    }

    #[test]
    fn a_new_instance_has_its_own_empty_folder() {
        let (_folder, data) = data();
        let (instances, _) = Instances::load(data.clone(), Vec::new);
        let one = instances.create(choices("  My World! "), None).unwrap();
        assert_eq!((one.choices.name.as_str(), one.folder.as_str()), ("My World!", "my_world"));
        assert!(data.with_game_folder("my_world").game_dir().is_dir());
        assert_eq!(instances.create(choices("my world"), None).unwrap().folder, "my_world-2");
        assert_eq!(instances.create(choices("default"), None).unwrap().folder, "instance");
        assert_eq!(instances.create(choices("Überleben"), None).unwrap().folder, "_berleben");
        assert_eq!(instances.create(choices("日本"), None).unwrap().folder, "instance-2");
        // One that was left behind isn't reused.
        std::fs::create_dir_all(data.with_game_folder("old").game_dir()).unwrap();
        assert_eq!(instances.create(choices("Old"), None).unwrap().folder, "old-2");

        let folder = data.with_game_folder("my_world").game_dir();
        instances.remove("my_world").unwrap();
        assert!(!folder.exists());
        assert!(instances.find("my_world").is_err());
    }

    #[test]
    fn choices_are_checked_and_win_over_the_settings() {
        let (_folder, data) = data();
        let (instances, _) = Instances::load(data, Vec::new);
        let refused = |choices: Choices| instances.create(choices, Some(16_000)).unwrap_err().to_string();
        assert_eq!(refused(choices("  ")), "Give the instance a name.");
        assert!(refused(choices(&"x".repeat(49))).contains("at most 48"));
        assert!(refused(Choices { memory_mb: Some(15_900), ..choices("Big") }).contains("16000 MiB"));
        assert!(refused(Choices { version: " ".to_string(), ..choices("None") }).contains("version"));

        let one = instances.create(choices("One"), None).unwrap();
        let changed = Choices { memory_mb: Some(6144), loader: Loader::Vanilla, ..choices("Two") };
        let edited = instances.edit(&one.id, changed, None).unwrap();
        assert_eq!((edited.id, edited.folder), (one.id, one.folder), "the folder stays");
        let settings = edited.choices.apply(&Settings::default());
        assert_eq!(settings.effective_max_memory_mb(Some(16_000)), 6144);
        assert_eq!(settings.game.loader, Loader::Vanilla);
        assert_eq!(settings.display, DisplaySettings::default());
    }

    #[test]
    fn time_is_counted_once_even_with_two_launchers() {
        let (_folder, data) = data();
        let (one, _) = Instances::load(data.clone(), Vec::new);
        let id = one.create(choices("Played"), None).unwrap().id;
        let (two, _) = Instances::load(data, Vec::new);
        one.started(&id);
        one.played(&id, 1000, 60);
        two.played(&id, 1000, 61);
        two.played(&id, 5000, 40);
        assert_eq!(two.find(&id).unwrap().seconds_played, 100);
        assert!(two.find(&id).unwrap().last_played.is_some());
    }

    #[test]
    fn a_damaged_list_is_kept_and_made_anew() {
        let (_folder, data) = data();
        std::fs::create_dir_all(data.root()).unwrap();
        std::fs::write(data.instances_file(), b"[{").unwrap();
        let (instances, notice) =
            Instances::load(data.clone(), || first(&[record("26.4.1", true, 1)], &Settings::default(), &[]));
        assert!(notice.unwrap().contains("instances.json.broken"));
        assert_eq!(instances.list().len(), 1);
        std::fs::write(
            data.instances_file(),
            br#"[{ "id": "x", "folder": "../..", "name": "Bad", "version": "26.4.1" }]"#,
        )
        .unwrap();
        assert!(Instances::load(data, || unreachable!()).0.list().is_empty(), "it leads out of the data folder");
    }
}

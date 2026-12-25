//! Layout of the Potent Client data folder.

use std::path::{Path, PathBuf};

/// Environment variable that overrides the data folder (tests, portable installs).
pub const DATA_DIR_ENV: &str = "POTENT_DATA_DIR";
/// The game's folder from before there were instances.
pub const DEFAULT_GAME_FOLDER: &str = "default";

/// The folder where the launcher keeps settings, caches and logs.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DataDir {
    root: PathBuf,
    /// The folder in `instances` that [`Self::game_dir`] means.
    game_folder: String,
}

impl DataDir {
    /// Use an explicit folder.
    pub fn at(root: impl Into<PathBuf>) -> Self {
        Self { root: root.into(), game_folder: DEFAULT_GAME_FOLDER.to_string() }
    }

    /// The same data folder, but with the game's own folder of another instance.
    pub fn with_game_folder(&self, name: &str) -> Self {
        Self { root: self.root.clone(), game_folder: name.to_string() }
    }

    /// The folder from `POTENT_DATA_DIR` if set, otherwise the usual per-user data folder for this
    /// OS: `~/.local/share/potent-client` on Linux, `%APPDATA%\PotentClient` on Windows,
    /// `~/Library/Application Support/PotentClient` on macOS. `None` if the OS reports no data folder.
    pub fn locate() -> Option<Self> {
        if let Some(dir) = std::env::var_os(DATA_DIR_ENV).filter(|v| !v.is_empty()) {
            return Some(Self::at(dir));
        }
        let name = if cfg!(target_os = "linux") { "potent-client" } else { "PotentClient" };
        dirs::data_dir().map(|base| Self::at(base.join(name)))
    }

    pub fn root(&self) -> &Path {
        &self.root
    }

    pub fn settings_file(&self) -> PathBuf {
        self.root.join("settings.json")
    }

    pub fn cache_dir(&self) -> PathBuf {
        self.root.join("cache")
    }

    pub fn logs_dir(&self) -> PathBuf {
        self.root.join("logs")
    }

    /// The launcher window's web engine data: its HTTP cache (news images) and storage.
    pub fn webview_dir(&self) -> PathBuf {
        self.root.join("webview")
    }

    /// Signed-in accounts: names, ids and skins. Tokens are never stored here.
    pub fn accounts_file(&self) -> PathBuf {
        self.root.join("accounts.json")
    }

    /// One folder per installed Minecraft version: its jar, its version files and `install.json`.
    pub fn versions_dir(&self) -> PathBuf {
        self.root.join("versions")
    }

    /// Java libraries, shared by all versions, in Maven layout.
    pub fn libraries_dir(&self) -> PathBuf {
        self.root.join("libraries")
    }

    /// Sounds, languages and other game assets, shared by all versions.
    pub fn assets_dir(&self) -> PathBuf {
        self.root.join("assets")
    }

    /// Java runtimes downloaded from Mojang.
    pub fn runtimes_dir(&self) -> PathBuf {
        self.root.join("runtimes")
    }

    /// Native libraries the game unpacks while it runs, one folder per version.
    pub fn natives_dir(&self) -> PathBuf {
        self.root.join("natives")
    }

    /// What the player calls their instances, and what each one is played with.
    pub fn instances_file(&self) -> PathBuf {
        self.root.join("instances.json")
    }

    /// One game folder per instance.
    pub fn instances_dir(&self) -> PathBuf {
        self.root.join("instances")
    }

    /// The game's own folder: worlds, screenshots, resource packs and `options.txt`.
    pub fn game_dir(&self) -> PathBuf {
        self.instances_dir().join(&self.game_folder)
    }

    /// Fabric mods for one Minecraft version. A mod is built for certain versions, so they are kept apart: an
    /// instance that moves to another version finds its old mods again when it moves back.
    pub fn mods_dir(&self, version_folder: &str) -> PathBuf {
        self.game_dir().join("mods").join(version_folder)
    }

    /// The Potent Client mod, and the two files through which it talks to the launcher.
    pub fn client_dir(&self) -> PathBuf {
        self.root.join("client")
    }

    /// Backgrounds that the player has chosen (`potent_launcher_core::plus`).
    pub fn pictures_dir(&self) -> PathBuf {
        self.root.join("pictures")
    }

    /// What the game printed, one file per start.
    pub fn game_logs_dir(&self) -> PathBuf {
        self.logs_dir().join("game")
    }

    /// A new version of the launcher on its way.
    pub fn updates_dir(&self) -> PathBuf {
        self.cache_dir().join("updates")
    }

    /// Which game is running, for a launcher that is opened meanwhile.
    pub fn running_game_file(&self) -> PathBuf {
        self.root.join("running-game.json")
    }

    /// Create the folder and its fixed subfolders if they are missing.
    pub fn ensure(&self) -> std::io::Result<()> {
        std::fs::create_dir_all(self.cache_dir())?;
        std::fs::create_dir_all(self.logs_dir())?;
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn layout_is_inside_root() {
        let dir = DataDir::at("/tmp/potent-test");
        assert_eq!(dir.settings_file(), Path::new("/tmp/potent-test/settings.json"));
        assert_eq!(dir.cache_dir(), Path::new("/tmp/potent-test/cache"));
        assert_eq!(dir.logs_dir(), Path::new("/tmp/potent-test/logs"));
        assert_eq!(dir.webview_dir(), Path::new("/tmp/potent-test/webview"));
        assert_eq!(dir.game_dir(), Path::new("/tmp/potent-test/instances/default"));
        assert_eq!(dir.mods_dir("26.4.1"), Path::new("/tmp/potent-test/instances/default/mods/26.4.1"));
        for folder in [
            dir.accounts_file(),
            dir.versions_dir(),
            dir.libraries_dir(),
            dir.assets_dir(),
            dir.runtimes_dir(),
            dir.natives_dir(),
            dir.client_dir(),
            dir.game_logs_dir(),
            dir.running_game_file(),
        ] {
            assert!(folder.starts_with("/tmp/potent-test"));
        }
    }
}

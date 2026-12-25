//! How much room everything takes, and making some.

use potent_shared::paths::DataDir;
use serde::Serialize;

use crate::game_log;
use crate::install::folder_size;

/// Sizes in bytes.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize)]
pub struct Storage {
    /// Minecraft versions, libraries, sounds and other files from Mojang and Fabric.
    pub game_files: u64,
    pub java: u64,
    /// Worlds, mods, resource packs.
    pub instances: Vec<FolderSize>,
    pub logs: u64,
    pub cache: u64,
    pub other: u64,
    pub total: u64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct FolderSize {
    pub folder: String,
    pub bytes: u64,
}

pub fn measure(data: &DataDir) -> Storage {
    let mut storage = Storage { total: folder_size(data.root()), ..Storage::default() };
    for folder in [data.versions_dir(), data.libraries_dir(), data.assets_dir(), data.natives_dir()] {
        storage.game_files += folder_size(&folder);
    }
    storage.java = folder_size(&data.runtimes_dir());
    for entry in std::fs::read_dir(data.instances_dir()).into_iter().flatten().flatten() {
        if entry.path().is_dir() {
            let folder = entry.file_name().to_string_lossy().into_owned();
            storage.instances.push(FolderSize { folder, bytes: folder_size(&entry.path()) });
        }
    }
    storage.instances.sort_by_key(|one| std::cmp::Reverse(one.bytes));
    storage.logs = folder_size(&data.logs_dir());
    storage.cache = folder_size(&data.cache_dir()) + folder_size(&data.webview_dir());
    let instances: u64 = storage.instances.iter().map(|one| one.bytes).sum();
    let known = storage.game_files + storage.java + instances + storage.logs + storage.cache;
    storage.other = storage.total.saturating_sub(known);
    storage
}

/// Delete saved answers of the online services. The list of checked files stays: making it again takes a while.
pub fn clear_cache(data: &DataDir) -> u64 {
    let mut freed = 0;
    for entry in std::fs::read_dir(data.cache_dir()).into_iter().flatten().flatten() {
        let path = entry.path();
        if entry.file_name() == "verified-files.json" {
            continue;
        }
        let (size, result) = if path.is_dir() {
            (folder_size(&path), std::fs::remove_dir_all(&path))
        } else {
            (entry.metadata().map_or(0, |meta| meta.len()), std::fs::remove_file(&path))
        };
        match result {
            Ok(()) => freed += size,
            Err(e) => tracing::warn!("could not delete {}: {e}", path.display()),
        }
    }
    freed
}

/// Delete the game's logs. `keep_newest` is for a game that is still writing its own.
pub fn clear_logs(data: &DataDir, keep_newest: bool) -> u64 {
    let folder = data.game_logs_dir();
    let logs = game_log::list(&folder).into_iter().skip(usize::from(keep_newest));
    logs.filter(|log| std::fs::remove_file(folder.join(&log.name)).is_ok()).map(|log| log.size_bytes).sum()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn everything_is_counted_once_and_only_the_cache_goes() {
        let folder = tempfile::tempdir().unwrap();
        let data = DataDir::at(folder.path());
        let write = |path: std::path::PathBuf, size: usize| {
            std::fs::create_dir_all(path.parent().unwrap()).unwrap();
            std::fs::write(path, vec![0; size]).unwrap();
        };
        write(data.versions_dir().join("26.4.1/26.4.1.jar"), 100);
        write(data.runtimes_dir().join("java"), 50);
        write(data.game_dir().join("saves/World/level.dat"), 20);
        write(data.with_game_folder("big").game_dir().join("x"), 30);
        write(data.cache_dir().join("news.json"), 7);
        write(data.cache_dir().join("modrinth/a.json"), 3);
        write(data.cache_dir().join("verified-files.json"), 5);
        write(data.game_logs_dir().join("2026-12-24_10-00-00.log"), 4);
        write(data.game_logs_dir().join("2026-12-24_11-00-00.log"), 6);
        write(data.settings_file(), 9);
        let storage = measure(&data);
        assert_eq!((storage.game_files, storage.java, storage.logs, storage.cache), (100, 50, 10, 15));
        let instances: Vec<_> = storage.instances.iter().map(|one| (one.folder.as_str(), one.bytes)).collect();
        assert_eq!(instances, [("big", 30), ("default", 20)]);
        assert_eq!((storage.other, storage.total), (9, 234));

        assert_eq!(clear_cache(&data), 10);
        assert!(data.cache_dir().join("verified-files.json").exists());
        assert_eq!(clear_logs(&data, true), 4);
        assert_eq!(clear_logs(&data, false), 6);
        assert!(data.game_dir().join("saves/World/level.dat").exists());
    }
}

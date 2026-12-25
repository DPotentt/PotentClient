//! Loading and saving `settings.json`.

use std::path::PathBuf;

use potent_shared::settings::{SCHEMA_VERSION, Settings};

use crate::error::{CoreError, Result};
use crate::fsutil;

#[derive(Debug, Clone)]
pub struct SettingsStore {
    path: PathBuf,
}

/// Loaded settings plus a message for the user when something needed attention.
#[derive(Debug, Clone)]
pub struct Loaded {
    pub settings: Settings,
    pub notice: Option<String>,
    /// The schema version the file was saved with. The current one if there was no usable file.
    pub saved_as: u32,
}

impl Loaded {
    fn defaults(notice: Option<String>) -> Self {
        Self { settings: Settings::default(), notice, saved_as: SCHEMA_VERSION }
    }
}

impl SettingsStore {
    pub fn new(path: PathBuf) -> Self {
        Self { path }
    }

    /// Load settings. Never fails: a missing file gives defaults, and a file that can't be parsed is
    /// renamed to `settings.json.broken-<time>` and replaced by defaults.
    pub fn load(&self) -> Loaded {
        let bytes = match std::fs::read(&self.path) {
            Ok(bytes) => bytes,
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Loaded::defaults(None),
            Err(e) => {
                let notice = format!("Could not read {}: {e}. Default settings are in use.", self.path.display());
                return Loaded::defaults(Some(notice));
            }
        };

        match serde_json::from_slice::<Settings>(&bytes) {
            Ok(mut settings) => {
                let notice = (settings.schema_version > SCHEMA_VERSION).then(|| {
                    "These settings were saved by a newer launcher. Options this version doesn't know were ignored."
                        .to_string()
                });
                let saved_as = std::mem::replace(&mut settings.schema_version, SCHEMA_VERSION);
                Loaded { settings, notice, saved_as }
            }
            Err(parse_error) => {
                // The technical details go to the log; the notice says what happened and where the
                // old file is.
                tracing::warn!("{} could not be parsed: {parse_error}", self.path.display());
                let notice = match fsutil::set_aside(&self.path) {
                    Some(name) => format!(
                        "Your settings file could not be read, so default settings are in use. The old file was kept as {name} in the data folder."
                    ),
                    None => "Your settings file could not be read, so default settings are in use. The old file could not be kept; the log has details.".to_string(),
                };
                Loaded::defaults(Some(notice))
            }
        }
    }

    /// Save settings atomically.
    pub fn save(&self, settings: &Settings) -> Result<()> {
        let mut settings = settings.clone();
        settings.schema_version = SCHEMA_VERSION;
        let json = serde_json::to_vec_pretty(&settings)
            .map_err(|e| CoreError::Invalid(format!("Could not encode settings: {e}")))?;
        fsutil::write_atomic(&self.path, &json).map_err(|e| CoreError::io(&self.path, e))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use potent_shared::settings::Preset;

    #[test]
    fn missing_file_gives_defaults() {
        let dir = tempfile::tempdir().unwrap();
        let loaded = SettingsStore::new(dir.path().join("settings.json")).load();
        assert_eq!(loaded.settings, Settings::default());
        assert!(loaded.notice.is_none());
    }

    #[test]
    fn save_then_load_round_trips() {
        let dir = tempfile::tempdir().unwrap();
        let store = SettingsStore::new(dir.path().join("settings.json"));
        let mut settings = Settings::default();
        settings.apply_preset(Preset::BatterySaver);
        settings.game.version = Some("26.4.1".into());
        store.save(&settings).unwrap();
        assert_eq!(store.load().settings, settings);
    }

    #[test]
    fn corrupt_file_is_backed_up_and_replaced_by_defaults() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("settings.json");
        std::fs::write(&path, b"{ this is not json").unwrap();
        let loaded = SettingsStore::new(path.clone()).load();
        assert_eq!(loaded.settings, Settings::default());
        let notice = loaded.notice.unwrap();
        assert!(notice.starts_with("Your settings file could not be read, so default settings are in use."));
        assert!(notice.contains("settings.json.broken-"), "{notice}");
        assert!(!path.exists());
        let backups: Vec<_> = std::fs::read_dir(dir.path())
            .unwrap()
            .flatten()
            .filter(|e| e.file_name().to_string_lossy().starts_with("settings.json.broken-"))
            .collect();
        assert_eq!(backups.len(), 1);
        assert_eq!(std::fs::read(backups[0].path()).unwrap(), b"{ this is not json");
    }

    #[test]
    fn newer_schema_is_loaded_with_a_notice() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("settings.json");
        std::fs::write(&path, br#"{ "schema_version": 99, "display": { "width": 1920, "height": 1080 } }"#).unwrap();
        let loaded = SettingsStore::new(path).load();
        assert_eq!(loaded.settings.display.width, 1920);
        assert_eq!(loaded.settings.schema_version, SCHEMA_VERSION);
        assert_eq!(loaded.saved_as, 99);
        assert!(loaded.notice.is_some());
    }
}

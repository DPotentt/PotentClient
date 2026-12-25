//! Minecraft's `options.txt`: one `key:value` per line. The launcher sets the few values it offers
//! and leaves every other line alone.

use std::path::Path;

use crate::error::{CoreError, Result};
use crate::fsutil;

/// Put `changes` into the text of an `options.txt`. Existing lines keep their place; new keys go to
/// the end.
fn merge(existing: &str, changes: &[(&str, String)]) -> String {
    let mut lines: Vec<String> = existing.lines().filter(|line| !line.is_empty()).map(str::to_string).collect();
    for (key, value) in changes {
        let line = format!("{key}:{value}");
        match lines.iter_mut().find(|l| l.split_once(':').is_some_and(|(k, _)| k == *key)) {
            Some(existing) => *existing = line,
            None => lines.push(line),
        }
    }
    let mut text = lines.join("\n");
    text.push('\n');
    text
}

/// Update `options.txt`, creating it if the game has never run.
///
/// `data_version` is the game's own number for the format of the file. A new file needs it: without
/// it the game treats the file as very old and "upgrades" it, which changes other settings.
pub fn update(path: &Path, changes: &[(&str, String)], data_version: Option<u32>) -> Result<()> {
    let existing = match std::fs::read(path) {
        Ok(bytes) => String::from_utf8_lossy(&bytes).into_owned(),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => match data_version {
            Some(version) => format!("version:{version}\n"),
            // Without the number it is safer to let the game write its own file first.
            None => return Ok(()),
        },
        Err(e) => return Err(CoreError::io(path, e)),
    };
    let updated = merge(&existing, changes);
    if updated != existing {
        fsutil::write_atomic(path, updated.as_bytes()).map_err(|e| CoreError::io(path, e))?;
    }
    Ok(())
}

/// The game's data version, from the `version.json` inside its jar.
pub fn data_version(client_jar: &Path) -> Option<u32> {
    #[derive(serde::Deserialize)]
    struct Embedded {
        world_version: u32,
    }
    let file = std::fs::File::open(client_jar).ok()?;
    let mut archive = zip::ZipArchive::new(file).ok()?;
    let entry = archive.by_name("version.json").ok()?;
    let embedded: Embedded = serde_json::from_reader(entry).ok()?;
    Some(embedded.world_version)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn changes_only_the_given_keys() {
        let existing = "version:4790\nfov:0.5\nmaxFps:120\nlastServer:play.example.org:25565\nenableVsync:true\n";
        let changed = merge(existing, &[("maxFps", "260".into()), ("fullscreen", "false".into())]);
        assert_eq!(
            changed,
            "version:4790\nfov:0.5\nmaxFps:260\nlastServer:play.example.org:25565\nenableVsync:true\nfullscreen:false\n"
        );
    }

    #[test]
    fn similar_keys_are_not_confused() {
        assert_eq!(merge("maxFpsMenu:1\n", &[("maxFps", "60".into())]), "maxFpsMenu:1\nmaxFps:60\n");
    }

    #[test]
    fn a_new_file_starts_with_the_data_version() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("game/options.txt");
        update(&path, &[("maxFps", "60".into())], None).unwrap();
        assert!(!path.exists(), "without a data version the game writes the first file itself");
        update(&path, &[("maxFps", "60".into())], Some(4790)).unwrap();
        assert_eq!(std::fs::read_to_string(&path).unwrap(), "version:4790\nmaxFps:60\n");
        update(&path, &[("maxFps", "120".into())], Some(9999)).unwrap();
        assert_eq!(std::fs::read_to_string(&path).unwrap(), "version:4790\nmaxFps:120\n");
    }

    #[test]
    fn reads_the_data_version_from_a_jar() {
        use std::io::Write;
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("client.jar");
        let mut jar = zip::ZipWriter::new(std::fs::File::create(&path).unwrap());
        jar.start_file("version.json", zip::write::SimpleFileOptions::default()).unwrap();
        jar.write_all(br#"{ "id": "26.4.1", "world_version": 4790, "protocol_version": 1 }"#).unwrap();
        jar.finish().unwrap();
        assert_eq!(data_version(&path), Some(4790));
        assert_eq!(data_version(&dir.path().join("missing.jar")), None);
    }
}

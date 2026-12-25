//! Small filesystem helpers.

use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

static TEMP_COUNTER: AtomicU64 = AtomicU64::new(0);

/// Write `bytes` to `path` so readers see either the old file or the complete new one, never a
/// partial write: write a temporary file in the same folder, flush it to disk, then rename it.
pub fn write_atomic(path: &Path, bytes: &[u8]) -> std::io::Result<()> {
    write(path, bytes, std::fs::File::options().write(true).create(true).truncate(true))
}

/// Like [`write_atomic`], for a file that other users of this computer must not read. On Windows, the
/// data folder is private anyway.
pub fn write_private(path: &Path, bytes: &[u8]) -> std::io::Result<()> {
    let mut options = std::fs::File::options();
    options.write(true).create(true).truncate(true);
    #[cfg(unix)]
    std::os::unix::fs::OpenOptionsExt::mode(&mut options, 0o600);
    write(path, bytes, &options)
}

fn write(path: &Path, bytes: &[u8], options: &std::fs::OpenOptions) -> std::io::Result<()> {
    let dir = path.parent().filter(|p| !p.as_os_str().is_empty()).unwrap_or(Path::new("."));
    std::fs::create_dir_all(dir)?;
    let name = path.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_else(|| "file".to_string());
    let counter = TEMP_COUNTER.fetch_add(1, Ordering::Relaxed);
    let temp = dir.join(format!(".{name}.tmp-{}-{counter}", std::process::id()));

    let result = (|| {
        let mut file = options.open(&temp)?;
        file.write_all(bytes)?;
        file.sync_all()?;
        drop(file);
        std::fs::rename(&temp, path)
    })();
    if result.is_err() {
        let _ = std::fs::remove_file(&temp);
    }
    result
}

/// Seconds since the Unix epoch.
pub fn unix_now() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0)
}

/// A file's modification time in seconds since the Unix epoch.
pub fn modified_unix(meta: &std::fs::Metadata) -> Option<u64> {
    meta.modified().ok()?.duration_since(UNIX_EPOCH).ok().map(|d| d.as_secs())
}

/// A file's modification time in nanoseconds since the Unix epoch. 0 if the system doesn't say.
pub fn modified_nanos(meta: &std::fs::Metadata) -> u64 {
    let since_epoch = meta.modified().ok().and_then(|t| t.duration_since(UNIX_EPOCH).ok());
    since_epoch.map_or(0, |d| u64::try_from(d.as_nanos()).unwrap_or(u64::MAX))
}

/// Join a relative path that came from a downloaded file list. Refuses anything that could lead out
/// of `base`: absolute paths, `..`, drive letters and backslashes.
pub fn safe_join(base: &Path, relative: &str) -> Option<PathBuf> {
    let safe = !relative.is_empty()
        && relative.split('/').all(|part| {
            !part.is_empty()
                && part != "."
                && part != ".."
                && !part.contains(['\\', ':', '\0', '*', '?', '"', '<', '>', '|'])
        });
    safe.then(|| relative.split('/').fold(base.to_path_buf(), |path, part| path.join(part)))
}

/// SHA-1 of a file as lowercase hex, read in pieces.
pub fn sha1_file(path: &Path) -> std::io::Result<String> {
    use std::io::Read;
    let mut file = std::fs::File::open(path)?;
    let mut hasher = sha1_smol::Sha1::new();
    let mut buffer = vec![0u8; 128 * 1024];
    loop {
        let read = file.read(&mut buffer)?;
        if read == 0 {
            return Ok(hasher.digest().to_string());
        }
        hasher.update(&buffer[..read]);
    }
}

/// SHA-1 of `bytes` as lowercase hex.
pub fn sha1_hex(bytes: &[u8]) -> String {
    sha1_smol::Sha1::from(bytes).digest().to_string()
}

/// Put a file or folder into the system's trash, so that a mistake can be undone. Tests delete it: their files have no place
/// in the trash of whoever runs them.
pub fn move_to_trash(path: &Path) -> crate::error::Result<()> {
    let failed = |e: String| {
        crate::error::CoreError::Invalid(format!("{} could not be moved to the trash: {e}", path.display()))
    };
    if cfg!(any(test, feature = "test-servers")) {
        let result = if path.is_dir() { std::fs::remove_dir_all(path) } else { std::fs::remove_file(path) };
        return result.map_err(|e| failed(e.to_string()));
    }
    trash::delete(path).map_err(|e| failed(e.to_string()))
}

/// Rename a file that can't be read to `<name>.broken-<time>`, so it is kept but not used. Returns
/// the new name, or `None` if that failed too.
pub fn set_aside(path: &Path) -> Option<String> {
    let name = format!("{}.broken-{}", path.file_name()?.to_string_lossy(), unix_now());
    match std::fs::rename(path, path.with_file_name(&name)) {
        Ok(()) => Some(name),
        Err(e) => {
            tracing::warn!("could not rename {} to {name}: {e}", path.display());
            None
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn atomic_write_replaces_content_and_leaves_no_temp_files() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("nested/file.json");
        write_atomic(&path, b"first").unwrap();
        write_atomic(&path, b"second").unwrap();
        assert_eq!(std::fs::read(&path).unwrap(), b"second");
        let leftovers = std::fs::read_dir(path.parent().unwrap()).unwrap().count();
        assert_eq!(leftovers, 1);
    }

    #[cfg(unix)]
    #[test]
    fn a_private_file_is_for_the_user_alone() {
        use std::os::unix::fs::PermissionsExt;
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("private.json");
        // Also if there was one that everybody could read.
        write_atomic(&path, b"first").unwrap();
        write_private(&path, b"second").unwrap();
        assert_eq!(std::fs::read(&path).unwrap(), b"second");
        assert_eq!(path.metadata().unwrap().permissions().mode() & 0o777, 0o600);
    }

    #[test]
    fn sha1_matches_known_value() {
        assert_eq!(sha1_hex(b"abc"), "a9993e364706816aba3e25717850c26c9cd0d89d");
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("abc");
        std::fs::write(&path, b"abc").unwrap();
        assert_eq!(sha1_file(&path).unwrap(), sha1_hex(b"abc"));
    }

    #[test]
    fn downloaded_paths_stay_inside_their_folder() {
        let base = Path::new("/data/libraries");
        assert_eq!(safe_join(base, "org/a/1.0/a-1.0.jar").unwrap(), Path::new("/data/libraries/org/a/1.0/a-1.0.jar"));
        for bad in ["", "/etc/passwd", "../x", "a/../../x", "a//b", "./a", "C:/x", "a\\..\\x", "a/b:stream"] {
            assert!(safe_join(base, bad).is_none(), "{bad}");
        }
    }
}

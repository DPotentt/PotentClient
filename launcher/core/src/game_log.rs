//! What the game prints, for the console. The game writes it to a file; the console reads what is new in it.

use std::io::{Read, Seek, SeekFrom};
use std::path::{Path, PathBuf};

use serde::Serialize;

use crate::error::{CoreError, Result};
use crate::fsutil;

/// The most that is read at once. A console that is opened late starts this far from the end.
const PART: u64 = 256 * 1024;

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct LogFile {
    /// The time of the start in UTC, and `.log`.
    pub name: String,
    pub size_bytes: u64,
    pub modified_at: u64,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize)]
pub struct LogPart {
    /// Whole lines only.
    pub text: String,
    /// Where the next part begins.
    pub next: u64,
    /// Something was left out before this part.
    pub skipped: bool,
    /// There is more to read right now.
    pub more: bool,
}

/// The logs, the newest first.
pub fn list(folder: &Path) -> Vec<LogFile> {
    let mut logs: Vec<LogFile> = std::fs::read_dir(folder)
        .into_iter()
        .flatten()
        .flatten()
        .filter_map(|entry| {
            let name = entry.file_name().into_string().ok().filter(|name| name.ends_with(".log"))?;
            let meta = entry.metadata().ok().filter(|meta| meta.is_file())?;
            Some(LogFile { name, size_bytes: meta.len(), modified_at: fsutil::modified_unix(&meta).unwrap_or(0) })
        })
        .collect();
    logs.sort_by(|a, b| b.name.cmp(&a.name));
    logs
}

pub fn path(folder: &Path, name: &str) -> Result<PathBuf> {
    let path = fsutil::safe_join(folder, name).filter(|_| name.ends_with(".log") && !name.contains('/'));
    path.filter(|path| path.is_file()).ok_or_else(|| CoreError::Invalid("That log doesn't exist any more.".to_string()))
}

/// Read on from `from`, or the last part of the log without it.
pub fn read(path: &Path, from: Option<u64>) -> Result<LogPart> {
    let failed = |e| CoreError::io(path, e);
    let mut file = std::fs::File::open(path).map_err(failed)?;
    let length = file.metadata().map_err(failed)?.len();
    let tail = length.saturating_sub(PART);
    // A shorter file than before is another one.
    let from = from.filter(|from| *from <= length);
    let start = from.unwrap_or(tail);
    file.seek(SeekFrom::Start(start)).map_err(failed)?;
    let mut bytes = Vec::new();
    file.take(PART).read_to_end(&mut bytes).map_err(failed)?;

    let read_to = start + bytes.len() as u64;
    let more = read_to < length;
    let skipped = from.is_none() && start > 0;
    let begin = if skipped { bytes.iter().position(|b| *b == b'\n').map_or(0, |at| at + 1) } else { 0 };
    // The game may be in the middle of a line. One without an end this long is shown in pieces.
    let end = match bytes.iter().rposition(|b| *b == b'\n') {
        Some(at) => at + 1,
        None if bytes.len() as u64 == PART => bytes.len(),
        None => 0,
    };
    let end = end.max(begin);
    let text = hide_tokens(&String::from_utf8_lossy(&bytes[begin..end]));
    Ok(LogPart { text, next: start + end as u64, skipped, more })
}

/// Sign-in tokens don't belong on a screen that may be recorded or shared. Neither the launcher nor Minecraft prints them,
/// but a mod might. They are three long words with dots between them, the first two beginning with `eyJ`.
pub(crate) fn hide_tokens(text: &str) -> String {
    let is_part = |c: char| c.is_ascii_alphanumeric() || matches!(c, '-' | '_' | '.');
    let mut shown = String::with_capacity(text.len());
    let mut rest = text;
    while let Some(at) = rest.find("eyJ") {
        let word = &rest[at..];
        let length = word.find(|c| !is_part(c)).unwrap_or(word.len());
        shown.push_str(&rest[..at]);
        if length >= 40 && word[..length].contains(".") {
            shown.push_str("[hidden]");
        } else {
            shown.push_str(&word[..length]);
        }
        rest = &word[length..];
    }
    shown.push_str(rest);
    shown
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_whole_lines_and_goes_on_where_it_stopped() {
        let folder = tempfile::tempdir().unwrap();
        let path = folder.path().join("a.log");
        std::fs::write(&path, "one\ntw").unwrap();
        let first = read(&path, None).unwrap();
        assert_eq!(first, LogPart { text: "one\n".into(), next: 4, skipped: false, more: false });
        std::fs::write(&path, "one\ntwo\nthree\n").unwrap();
        let second = read(&path, Some(first.next)).unwrap();
        assert_eq!((second.text.as_str(), second.next), ("two\nthree\n", 14));
        assert_eq!(read(&path, Some(14)).unwrap().text, "");
        // Another, shorter log.
        std::fs::write(&path, "new\n").unwrap();
        assert_eq!(read(&path, Some(14)).unwrap().text, "new\n");
    }

    #[test]
    fn a_long_log_begins_near_its_end() {
        let folder = tempfile::tempdir().unwrap();
        let path = folder.path().join("a.log");
        let line = "a line of the log, which is ü bit long\n";
        std::fs::write(&path, line.repeat(20_000)).unwrap();
        let part = read(&path, None).unwrap();
        assert!(part.skipped && !part.more);
        assert!(part.text.starts_with("a line") && part.text.ends_with("long\n"));
        // From the start, in several parts.
        let (mut next, mut text) = (0, String::new());
        loop {
            let part = read(&path, Some(next)).unwrap();
            next = part.next;
            text.push_str(&part.text);
            if !part.more {
                break;
            }
        }
        assert_eq!(text, line.repeat(20_000));
    }

    #[test]
    fn only_logs_can_be_read() {
        let folder = tempfile::tempdir().unwrap();
        let logs = folder.path().join("logs");
        std::fs::create_dir_all(&logs).unwrap();
        std::fs::write(folder.path().join("secret.log"), "x").unwrap();
        std::fs::write(logs.join("2026-12-24_10-00-00.log"), "x").unwrap();
        std::fs::write(logs.join("2026-12-24_11-00-00.log"), "x").unwrap();
        std::fs::write(logs.join("notes.txt"), "x").unwrap();
        let names: Vec<String> = list(&logs).into_iter().map(|log| log.name).collect();
        assert_eq!(names, ["2026-12-24_11-00-00.log", "2026-12-24_10-00-00.log"]);
        assert!(path(&logs, &names[0]).is_ok());
        for bad in ["../secret.log", "notes.txt", "missing.log", ""] {
            assert!(path(&logs, bad).is_err(), "{bad}");
        }
    }

    #[test]
    fn tokens_are_never_shown() {
        let token = format!("eyJ{}.eyJ{}.{}", "a".repeat(30), "b".repeat(30), "c-_".repeat(20));
        let text = format!("Session {token} and eyJust a word\n");
        assert_eq!(hide_tokens(&text), "Session [hidden] and eyJust a word\n");
    }
}

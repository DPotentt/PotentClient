//! A note about the running game. The game goes on when the launcher is closed, so a launcher that is
//! opened meanwhile has to find out about it: it must not offer to start a second game in the same
//! folder, or to remove files the game is using.

use std::path::PathBuf;

use potent_shared::paths::DataDir;
use serde::{Deserialize, Serialize};
use sysinfo::{Pid, ProcessRefreshKind, ProcessStatus, ProcessesToUpdate, System};

use crate::fsutil;
use crate::instances::Instance;

/// The start time that the system reports moves a little when the clock is corrected.
const TOLERANCE_SECONDS: u64 = 10;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct GameNote {
    pub version: String,
    /// The version of the client mod it was started with.
    #[serde(default)]
    pub client_mod: Option<String>,
    pub pid: u32,
    /// Unix seconds, as reported by the system. Numbers of ended processes are used again, but the
    /// next process with this number started at another time.
    pub started_at: u64,
    /// What the game prints.
    pub log: PathBuf,
    #[serde(default)]
    pub instance: Option<Instance>,
}

impl GameNote {
    /// Note a game that was just started. `None` if it has already ended.
    pub fn new(
        version: String,
        client_mod: Option<String>,
        pid: u32,
        log: PathBuf,
        instance: Option<Instance>,
    ) -> Option<Self> {
        Some(Self { version, client_mod, pid, started_at: start_time(pid)?, log, instance })
    }

    pub fn load(data: &DataDir) -> Option<Self> {
        let bytes = std::fs::read(data.running_game_file()).ok()?;
        serde_json::from_slice(&bytes).ok()
    }

    pub fn save(&self, data: &DataDir) {
        let json = serde_json::to_vec_pretty(self).unwrap_or_default();
        if let Err(e) = fsutil::write_atomic(&data.running_game_file(), &json) {
            tracing::warn!("could not note the running game: {e}");
        }
    }

    /// Delete the note, unless it is about another game by now.
    pub fn delete(&self, data: &DataDir) {
        if Self::load(data).is_none_or(|note| note == *self) {
            let _ = std::fs::remove_file(data.running_game_file());
        }
    }

    pub fn is_running(&self) -> bool {
        start_time(self.pid).is_some_and(|time| time.abs_diff(self.started_at) <= TOLERANCE_SECONDS)
    }
}

/// When a process started, in Unix seconds, or `None` if it isn't running.
fn start_time(pid: u32) -> Option<u64> {
    let pid = Pid::from_u32(pid);
    let mut system = System::new().ok()?;
    system.refresh_processes_specifics(ProcessesToUpdate::Some(&[pid]), true, ProcessRefreshKind::nothing());
    let process = system.process(pid)?;
    // An ended process stays in the list until its parent has asked how it ended.
    let ended = matches!(process.status(), ProcessStatus::Zombie | ProcessStatus::Dead);
    (!ended && !has_ended(pid.as_u32())).then(|| process.start_time())
}

/// Windows keeps an ended process in its list for as long as any program holds on to it.
#[cfg(windows)]
fn has_ended(pid: u32) -> bool {
    use windows_sys::Win32::Foundation::{CloseHandle, WAIT_OBJECT_0};
    use windows_sys::Win32::System::Threading::{OpenProcess, PROCESS_SYNCHRONIZE, WaitForSingleObject};
    // SAFETY: the handle is checked, used only here and closed once.
    unsafe {
        let process = OpenProcess(PROCESS_SYNCHRONIZE, 0, pid);
        if process.is_null() {
            return false;
        }
        let ended = WaitForSingleObject(process, 0) == WAIT_OBJECT_0;
        CloseHandle(process);
        ended
    }
}

#[cfg(not(windows))]
fn has_ended(_pid: u32) -> bool {
    false
}

#[cfg(test)]
mod tests {
    use super::*;

    fn data() -> (tempfile::TempDir, DataDir) {
        let folder = tempfile::tempdir().unwrap();
        let data = DataDir::at(folder.path());
        (folder, data)
    }

    #[test]
    fn a_note_is_kept_until_its_game_ends() {
        let (_folder, data) = data();
        assert_eq!(GameNote::load(&data), None);
        // This test is a process that certainly runs.
        let client_mod = Some("0.1.0+26.4.1".to_string());
        let note = GameNote::new("26.4.1".into(), client_mod, std::process::id(), "game.log".into(), None).unwrap();
        note.save(&data);
        assert_eq!(GameNote::load(&data).as_ref(), Some(&note));
        assert!(note.is_running());

        let older = GameNote { started_at: note.started_at - 60, ..note.clone() };
        older.delete(&data);
        assert_eq!(GameNote::load(&data).as_ref(), Some(&note), "only its own note is deleted");
        note.delete(&data);
        assert_eq!(GameNote::load(&data), None);
    }

    #[test]
    fn another_process_with_the_same_number_is_not_the_game() {
        let note = GameNote::new("26.4.1".into(), None, std::process::id(), "game.log".into(), None).unwrap();
        let clock_corrected = GameNote { started_at: note.started_at + 2, ..note.clone() };
        assert!(clock_corrected.is_running());
        let long_ago = GameNote { started_at: note.started_at - 3600, ..note };
        assert!(!long_ago.is_running());
    }

    #[test]
    fn a_process_that_has_ended_is_not_running() {
        let mut child = std::process::Command::new(std::env::current_exe().unwrap())
            .arg("--list")
            .stdout(std::process::Stdio::null())
            .spawn()
            .unwrap();
        let note = GameNote::new("26.4.1".into(), None, child.id(), "game.log".into(), None);
        child.wait().unwrap();
        assert!(note.is_none_or(|note| !note.is_running()));
        assert_eq!(GameNote::new("26.4.1".into(), None, child.id(), "game.log".into(), None), None);
    }

    #[test]
    fn a_damaged_note_counts_as_none() {
        let (_folder, data) = data();
        std::fs::write(data.running_game_file(), b"{ not json").unwrap();
        assert_eq!(GameNote::load(&data), None);
    }
}

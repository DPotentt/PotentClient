//! Downloading many files and making sure they are the right ones.
//!
//! Every file has a SHA-1 from Mojang or Fabric. A download is written under a temporary name,
//! checked, and only then given its real name, so a file with its real name is always complete. If
//! the launcher is closed or killed half-way, the next run keeps every finished file and fetches the
//! rest.

use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, AtomicUsize, Ordering};
use std::sync::{Arc, Mutex, PoisonError};
use std::time::Duration;

use serde::{Deserialize, Serialize};
use tokio::io::AsyncWriteExt;
use tokio_util::sync::CancellationToken;

use crate::error::{CoreError, Result, describe, file_at};
use crate::fsutil;

/// Downloads running at the same time, unless the settings say otherwise.
const PARALLEL: usize = 16;
/// Attempts per file before giving up.
const MAX_ATTEMPTS: u32 = 5;
/// First pause before trying again; it doubles each time. Stand-in servers need no rest.
const FIRST_RETRY_DELAY: Duration = Duration::from_millis(if cfg!(feature = "test-servers") { 10 } else { 400 });
/// Files up to this size are collected in memory and written in one go.
const SMALL_FILE: u64 = 1024 * 1024;
/// A file whose size isn't known in advance may not be bigger than this.
const MAX_UNKNOWN_SIZE: u64 = 256 * 1024 * 1024;
/// Checking files is disk and CPU work: use a few threads, but leave some of the computer free.
const MAX_CHECK_THREADS: usize = 8;

/// A file the game needs: where it comes from, where it goes and what it must contain.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RemoteFile {
    pub url: String,
    pub path: PathBuf,
    pub sha1: String,
    pub size: Option<u64>,
    /// Needs permission to run (Linux and macOS).
    pub executable: bool,
}

/// How closely to look at files that are already there.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Check {
    /// Trust a file that was verified before and hasn't been touched since (same size and
    /// modification time). Anything else is read and compared with its SHA-1.
    Quick,
    /// Read every file and compare it with its SHA-1.
    Full,
}

/// Live totals of a running download, for the progress display.
#[derive(Debug, Default)]
pub struct Counters {
    pub files_total: AtomicU64,
    pub files_done: AtomicU64,
    pub bytes_total: AtomicU64,
    pub bytes_done: AtomicU64,
}

/// What [`Downloader::ensure`] did.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub struct Outcome {
    /// Files that were already there and correct.
    pub kept: usize,
    /// Files that were missing.
    pub added: usize,
    /// Files that were there but wrong, and were replaced.
    pub repaired: usize,
    pub downloaded_bytes: u64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum State {
    Good,
    Missing,
    Wrong,
}

/// Remembers which files were verified, so a normal start doesn't have to read hundreds of
/// megabytes. Safe to lose: everything is then verified again.
#[derive(Debug)]
pub struct VerifiedFiles {
    path: PathBuf,
    root: PathBuf,
    entries: Mutex<HashMap<String, Verified>>,
    changed: AtomicBool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
struct Verified {
    size: u64,
    modified: u64,
    sha1: String,
}

impl VerifiedFiles {
    /// Load the list kept at `path`. File names are stored relative to `root`.
    pub fn load(path: PathBuf, root: PathBuf) -> Self {
        let entries = std::fs::read(&path).ok().and_then(|bytes| serde_json::from_slice(&bytes).ok());
        Self { path, root, entries: Mutex::new(entries.unwrap_or_default()), changed: AtomicBool::new(false) }
    }

    fn key(&self, path: &Path) -> String {
        path.strip_prefix(&self.root).unwrap_or(path).to_string_lossy().replace('\\', "/")
    }

    fn entries(&self) -> std::sync::MutexGuard<'_, HashMap<String, Verified>> {
        self.entries.lock().unwrap_or_else(PoisonError::into_inner)
    }

    fn is_verified(&self, path: &Path, meta: &std::fs::Metadata, sha1: &str) -> bool {
        self.entries().get(&self.key(path)).is_some_and(|known| {
            known.size == meta.len()
                && known.modified == fsutil::modified_nanos(meta)
                && known.sha1.eq_ignore_ascii_case(sha1)
        })
    }

    fn remember(&self, path: &Path, meta: &std::fs::Metadata, sha1: &str) {
        let entry =
            Verified { size: meta.len(), modified: fsutil::modified_nanos(meta), sha1: sha1.to_ascii_lowercase() };
        self.entries().insert(self.key(path), entry);
        self.changed.store(true, Ordering::Relaxed);
    }

    /// Drop files that no longer exist from the list.
    pub fn forget_missing(&self) {
        let root = self.root.clone();
        self.entries().retain(|name, _| root.join(name).exists());
        self.changed.store(true, Ordering::Relaxed);
    }

    /// Write the list to disk if it changed.
    pub fn save(&self) {
        if !self.changed.swap(false, Ordering::Relaxed) {
            return;
        }
        let json = serde_json::to_vec(&*self.entries()).unwrap_or_default();
        if let Err(e) = fsutil::write_atomic(&self.path, &json) {
            tracing::warn!("could not save the list of verified files: {e}");
        }
    }
}

#[derive(Debug, Clone)]
pub struct Downloader {
    client: reqwest::Client,
    verified: Arc<VerifiedFiles>,
    /// Downloads running at the same time.
    parallel: Arc<AtomicUsize>,
}

impl Downloader {
    /// `client` must not have a total time limit: big files take as long as they take.
    pub fn new(client: reqwest::Client, verified: Arc<VerifiedFiles>) -> Self {
        Self { client, verified, parallel: Arc::new(AtomicUsize::new(PARALLEL)) }
    }

    /// How many files are downloaded at the same time from now on. 0 is the usual number.
    pub fn set_parallel(&self, parallel: u32) {
        let parallel = if parallel == 0 { PARALLEL } else { parallel as usize };
        self.parallel.store(parallel, Ordering::Relaxed);
    }

    /// Make sure every file is there and correct, downloading what isn't. Finished files are kept
    /// when it fails or is cancelled.
    pub async fn ensure(
        &self,
        files: Vec<RemoteFile>,
        check: Check,
        counters: &Arc<Counters>,
        cancel: &CancellationToken,
    ) -> Result<Outcome> {
        let result = self.ensure_inner(files, check, counters, cancel).await;
        let verified = Arc::clone(&self.verified);
        let _ = tokio::task::spawn_blocking(move || verified.save()).await;
        result
    }

    async fn ensure_inner(
        &self,
        mut files: Vec<RemoteFile>,
        check: Check,
        counters: &Arc<Counters>,
        cancel: &CancellationToken,
    ) -> Result<Outcome> {
        // The same library can be listed twice; two downloads must never write to one file.
        let mut seen = std::collections::HashSet::new();
        files.retain(|file| seen.insert(file.path.clone()));

        let verified = Arc::clone(&self.verified);
        let token = cancel.clone();
        let (files, states) =
            tokio::task::spawn_blocking(move || check_files(files, check, &verified, &token)).await.map_err(crashed)?;
        if cancel.is_cancelled() {
            return Err(CoreError::Cancelled);
        }

        let mut outcome = Outcome::default();
        let mut needed = Vec::new();
        for (file, state) in files.into_iter().zip(states) {
            match state {
                State::Good => outcome.kept += 1,
                State::Missing => {
                    outcome.added += 1;
                    needed.push(file);
                }
                State::Wrong => {
                    tracing::warn!("{} is damaged or out of date; downloading it again", file.path.display());
                    outcome.repaired += 1;
                    needed.push(file);
                }
            }
        }
        if needed.is_empty() {
            return Ok(outcome);
        }

        // Biggest first: the long downloads then overlap with the many small ones instead of being
        // left alone at the end.
        needed.sort_by_key(|file| std::cmp::Reverse(file.size.unwrap_or(0)));
        counters.files_total.store(needed.len() as u64, Ordering::Relaxed);
        counters.bytes_total.store(needed.iter().filter_map(|file| file.size).sum(), Ordering::Relaxed);

        // The first file that can't be downloaded stops the others.
        let stop = cancel.child_token();
        let needed = Arc::new(needed);
        let next = Arc::new(AtomicUsize::new(0));
        let mut workers = tokio::task::JoinSet::new();
        for _ in 0..self.parallel.load(Ordering::Relaxed).min(needed.len()) {
            let (this, needed, next) = (self.clone(), Arc::clone(&needed), Arc::clone(&next));
            let (counters, stop) = (Arc::clone(counters), stop.clone());
            workers.spawn(async move {
                let mut bytes = 0;
                while let Some(file) = needed.get(next.fetch_add(1, Ordering::Relaxed)) {
                    bytes += this.fetch(file, &counters, &stop).await?;
                    counters.files_done.fetch_add(1, Ordering::Relaxed);
                }
                Ok::<u64, CoreError>(bytes)
            });
        }
        let mut failure = None;
        while let Some(result) = workers.join_next().await {
            match result.map_err(crashed).and_then(|r| r) {
                Ok(bytes) => outcome.downloaded_bytes += bytes,
                Err(error) => {
                    stop.cancel();
                    // Workers stopped because of the failure report "cancelled"; keep the reason.
                    if failure.is_none() || matches!(failure, Some(CoreError::Cancelled)) {
                        failure = Some(error);
                    }
                }
            }
        }
        match failure {
            _ if cancel.is_cancelled() => Err(CoreError::Cancelled),
            Some(error) => Err(error),
            None => Ok(outcome),
        }
    }

    /// Download one file, trying again when the problem may be temporary.
    async fn fetch(&self, file: &RemoteFile, counters: &Counters, stop: &CancellationToken) -> Result<u64> {
        let mut delay = FIRST_RETRY_DELAY;
        for attempt in 1.. {
            // Bytes counted by this attempt, taken back if it fails.
            let counted = AtomicU64::new(0);
            let failure = match self.fetch_once(file, counters, &counted, stop).await {
                Ok(()) => return Ok(counted.into_inner()),
                Err(failure) => failure,
            };
            counters.bytes_done.fetch_sub(counted.into_inner(), Ordering::Relaxed);
            if matches!(failure.error, CoreError::Cancelled) {
                return Err(failure.error);
            }
            if !failure.temporary || attempt == MAX_ATTEMPTS {
                tracing::warn!("{} failed: {:?}", file.url, failure.error);
                return Err(failure.error);
            }
            let wait = failure.retry_after.unwrap_or(delay);
            tracing::warn!("{} failed (attempt {attempt}), trying again: {:?}", file.url, failure.error);
            tokio::select! {
                () = stop.cancelled() => return Err(CoreError::Cancelled),
                () = tokio::time::sleep(wait) => {}
            }
            delay *= 2;
        }
        unreachable!("the loop returns by the last attempt")
    }

    /// Only waiting for the network is given up when it should stop. The system goes on with work on the disk that nobody
    /// waits for, and that would get into the way of the next download of the same file.
    async fn fetch_once(
        &self,
        file: &RemoteFile,
        counters: &Counters,
        counted: &AtomicU64,
        stop: &CancellationToken,
    ) -> Result<(), Failure> {
        let network = |e: reqwest::Error| Failure::temporary(crate::http::network_error(&file.url, &e));
        let mut response = unless(stop, self.client.get(&file.url).send()).await?.map_err(network)?;
        let status = response.status();
        if !status.is_success() {
            let error = CoreError::Http { url: file.url.clone(), status: status.as_u16() };
            let temporary = crate::http::is_temporary(status.as_u16());
            let retry_after = response
                .headers()
                .get(reqwest::header::RETRY_AFTER)
                .and_then(|v| v.to_str().ok()?.parse().ok())
                .map(|seconds: u64| Duration::from_secs(seconds.min(30)));
            return Err(Failure { error, temporary, retry_after });
        }

        let limit = file.size.unwrap_or(MAX_UNKNOWN_SIZE);
        let count = |bytes: usize| {
            counters.bytes_done.fetch_add(bytes as u64, Ordering::Relaxed);
            counted.fetch_add(bytes as u64, Ordering::Relaxed);
        };
        let wrong_size = |got: u64| {
            let expected = file.size.map_or_else(|| format!("at most {limit}"), |size| size.to_string());
            let what = file_at(&file.url);
            Failure::temporary(CoreError::Invalid(format!(
                "{what} arrived damaged: {got} bytes instead of {expected}. Try again later."
            )))
        };
        let disk = |e: std::io::Error| Failure::permanent(CoreError::io(&file.path, e));
        let folder = file.path.parent().unwrap_or(Path::new("."));
        let temp = temporary_name(&file.path);
        tokio::fs::create_dir_all(folder).await.map_err(disk)?;

        let mut hasher = sha1_smol::Sha1::new();
        let mut received = 0u64;
        if limit <= SMALL_FILE {
            let mut body = Vec::with_capacity(limit as usize);
            while let Some(chunk) = unless(stop, response.chunk()).await?.map_err(network)? {
                received += chunk.len() as u64;
                if received > limit {
                    return Err(wrong_size(received));
                }
                hasher.update(&chunk);
                count(chunk.len());
                body.extend_from_slice(&chunk);
            }
            tokio::fs::write(&temp, &body).await.map_err(disk)?;
        } else {
            let mut out = tokio::fs::File::create(&temp).await.map_err(disk)?;
            let arrived = async {
                while let Some(chunk) = unless(stop, response.chunk()).await?.map_err(network)? {
                    received += chunk.len() as u64;
                    if received > limit {
                        return Err(wrong_size(received));
                    }
                    hasher.update(&chunk);
                    count(chunk.len());
                    out.write_all(&chunk).await.map_err(disk)?;
                }
                Ok(())
            }
            .await;
            // Waits for the last write, also after a problem.
            let written = out.flush().await.map_err(disk);
            arrived.and(written)?;
        }
        if file.size.is_some_and(|size| size != received) {
            return Err(wrong_size(received));
        }
        let actual = hasher.digest().to_string();
        if !actual.eq_ignore_ascii_case(&file.sha1) {
            return Err(Failure::temporary(CoreError::Checksum {
                url: file.url.clone(),
                expected: file.sha1.clone(),
                actual,
            }));
        }

        let (path, executable, sha1) = (file.path.clone(), file.executable, file.sha1.clone());
        let verified = Arc::clone(&self.verified);
        tokio::task::spawn_blocking(move || {
            if executable {
                make_executable(&temp)?;
            }
            std::fs::rename(&temp, &path)?;
            verified.remember(&path, &std::fs::metadata(&path)?, &sha1);
            Ok(())
        })
        .await
        .map_err(|e| Failure::permanent(crashed(e)))?
        .map_err(disk)
    }
}

/// What comes of this, unless it should stop first.
async fn unless<T>(stop: &CancellationToken, work: impl Future<Output = T>) -> Result<T, Failure> {
    tokio::select! {
        biased;
        () = stop.cancelled() => Err(Failure::permanent(CoreError::Cancelled)),
        result = work => Ok(result),
    }
}

/// Why a download attempt failed and whether trying again makes sense.
struct Failure {
    error: CoreError,
    temporary: bool,
    retry_after: Option<Duration>,
}

impl Failure {
    fn temporary(error: CoreError) -> Self {
        Self { error, temporary: true, retry_after: None }
    }

    fn permanent(error: CoreError) -> Self {
        Self { error, temporary: false, retry_after: None }
    }
}

fn crashed(e: tokio::task::JoinError) -> CoreError {
    CoreError::Invalid(format!("A download task stopped unexpectedly: {}", describe(&e)))
}

/// `folder/.name.part`. The same name every time, so an interrupted download is overwritten by the
/// next attempt and never piles up.
fn temporary_name(path: &Path) -> PathBuf {
    let name = path.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    path.with_file_name(format!(".{name}.part"))
}

#[cfg(unix)]
fn make_executable(path: &Path) -> std::io::Result<()> {
    use std::os::unix::fs::PermissionsExt;
    std::fs::set_permissions(path, std::fs::Permissions::from_mode(0o755))
}

#[cfg(not(unix))]
fn make_executable(_path: &Path) -> std::io::Result<()> {
    Ok(())
}

#[cfg(unix)]
fn is_executable(meta: &std::fs::Metadata) -> bool {
    use std::os::unix::fs::PermissionsExt;
    meta.permissions().mode() & 0o100 != 0
}

#[cfg(not(unix))]
fn is_executable(_meta: &std::fs::Metadata) -> bool {
    true
}

/// Look at every file on a few threads. Returns the files in the same order with their state.
fn check_files(
    files: Vec<RemoteFile>,
    check: Check,
    verified: &VerifiedFiles,
    cancel: &CancellationToken,
) -> (Vec<RemoteFile>, Vec<State>) {
    let threads = std::thread::available_parallelism().map_or(1, |n| n.get()).min(MAX_CHECK_THREADS);
    let next = AtomicUsize::new(0);
    let states: Vec<Mutex<State>> = files.iter().map(|_| Mutex::new(State::Missing)).collect();
    std::thread::scope(|scope| {
        for _ in 0..threads {
            scope.spawn(|| {
                while !cancel.is_cancelled() {
                    let i = next.fetch_add(1, Ordering::Relaxed);
                    let Some(file) = files.get(i) else { break };
                    *states[i].lock().unwrap_or_else(PoisonError::into_inner) = check_file(file, check, verified);
                }
            });
        }
    });
    let states = states.into_iter().map(|s| s.into_inner().unwrap_or_else(PoisonError::into_inner)).collect();
    (files, states)
}

fn check_file(file: &RemoteFile, check: Check, verified: &VerifiedFiles) -> State {
    let Ok(meta) = std::fs::metadata(&file.path) else { return State::Missing };
    if !meta.is_file() || file.size.is_some_and(|size| size != meta.len()) {
        return State::Wrong;
    }
    if check == Check::Full || !verified.is_verified(&file.path, &meta, &file.sha1) {
        match fsutil::sha1_file(&file.path) {
            Ok(actual) if actual.eq_ignore_ascii_case(&file.sha1) => {
                verified.remember(&file.path, &meta, &file.sha1);
            }
            _ => return State::Wrong,
        }
    }
    if file.executable && !is_executable(&meta) && make_executable(&file.path).is_err() {
        return State::Wrong;
    }
    State::Good
}

//! Installing and running the game in the background, one job at a time, and the status the
//! interface shows meanwhile.

use std::collections::VecDeque;
use std::future::pending;
use std::sync::atomic::Ordering;
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use std::time::{Duration, Instant, SystemTime};

use potent_shared::paths::DataDir;
use potent_shared::settings::Settings;
use serde::Serialize;
use tokio::sync::watch;
use tokio_util::sync::CancellationToken;

use crate::account_line::AccountLine;
use crate::client_mod::{self, ClientMod, ModStatus};
use crate::downloads::{Counters, Outcome};
use crate::error::{CoreError, Result};
use crate::fsutil;
use crate::game_note::GameNote;
use crate::install::{InstallOptions, Installer};
use crate::instances::{Instance, Instances};
use crate::launch::{self, Player};

/// How often progress is reported.
const PROGRESS_INTERVAL: Duration = Duration::from_millis(250);
/// The download speed is an average over this much time.
const SPEED_WINDOW: Duration = Duration::from_secs(4);
/// How often to look whether a game that another launcher started is still running.
const RUNNING_CHECK_INTERVAL: Duration = Duration::from_secs(1);
/// How often to look for the client mod's answer while the game loads.
const MOD_CHECK_INTERVAL: Duration = Duration::from_millis(250);

/// What the launcher is doing with the game right now.
#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
#[serde(tag = "state", rename_all = "snake_case")]
pub enum Activity {
    Idle,
    /// Reading version files and looking at what is already installed.
    Checking {
        version: String,
    },
    Downloading {
        version: String,
        #[serde(flatten)]
        progress: Progress,
    },
    Removing {
        version: String,
    },
    Running {
        version: String,
        pid: u32,
        /// Unix seconds.
        started_at: u64,
        /// The game was asked to close and hasn't yet.
        closing: bool,
        /// `None` if the game was started without the client mod.
        client_mod: Option<ModStatus>,
    },
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize)]
pub struct Progress {
    pub files_done: u64,
    pub files_total: u64,
    pub bytes_done: u64,
    pub bytes_total: u64,
    pub bytes_per_second: u64,
}

/// What the launcher is doing, and how the last thing it did turned out. At most one of the other
/// fields is set.
#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct GameStatus {
    pub activity: Activity,
    /// The id of the instance that this is about. `None` if it is about a version.
    pub instance: Option<String>,
    /// Why the last job failed.
    pub error: Option<String>,
    /// What the last install, check or removal did.
    pub report: Option<JobReport>,
    /// How the last game ended.
    pub last_exit: Option<GameExit>,
}

impl GameStatus {
    fn new(activity: Activity, instance: Option<String>) -> Self {
        Self { activity, instance, error: None, report: None, last_exit: None }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
#[serde(tag = "job", rename_all = "snake_case")]
pub enum JobReport {
    /// All `files` of the version are there and correct now.
    Installed {
        version: String,
        files: usize,
        added: usize,
        repaired: usize,
        downloaded_bytes: u64,
    },
    Removed {
        version: String,
        freed_bytes: u64,
    },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct GameExit {
    pub version: String,
    /// The game ended by itself with an error.
    pub crashed: bool,
    /// `None` if the system ended it, or if another launcher started it.
    pub code: Option<i32>,
    pub seconds: u64,
    /// What the game printed.
    pub log: String,
    pub crash_report: Option<String>,
    /// How far the client mod had come. `None` if the game was started without it.
    pub client_mod: Option<ModStatus>,
}

/// What to start.
#[derive(Debug, Clone)]
pub struct PlayOptions {
    pub install: InstallOptions,
    /// Start with this client mod. It has to support the version, and needs Fabric.
    pub client_mod: Option<ClientMod>,
    /// `None` plays with the launcher's own settings, in the folder from before there were instances.
    pub instance: Option<Instance>,
}

#[derive(Debug)]
pub struct Game {
    data: DataDir,
    installer: Installer,
    /// The launcher's current settings.
    settings: watch::Receiver<Settings>,
    total_memory_mb: Option<u64>,
    /// What the client mod can ask while the game runs.
    account_line: Arc<AccountLine>,
    instances: Arc<Instances>,
    status: watch::Sender<GameStatus>,
    /// Set while a job runs. Cancelling it stops an install, or ends the game by force.
    current: Mutex<Option<CancellationToken>>,
}

/// A running job. Dropping it, even because of a bug in the job, makes the launcher free again.
struct Job {
    game: Arc<Game>,
    cancel: CancellationToken,
}

impl Drop for Job {
    fn drop(&mut self) {
        *self.game.current() = None;
        self.game.set(Activity::Idle);
    }
}

impl Game {
    pub fn new(
        data: DataDir,
        installer: Installer,
        settings: watch::Receiver<Settings>,
        total_memory_mb: Option<u64>,
        account_line: Arc<AccountLine>,
        instances: Arc<Instances>,
    ) -> Arc<Self> {
        let (status, current) = (watch::Sender::new(GameStatus::new(Activity::Idle, None)), Mutex::new(None));
        Arc::new(Self { data, installer, settings, total_memory_mb, account_line, instances, status, current })
    }

    pub fn installer(&self) -> &Installer {
        &self.installer
    }

    pub fn status(&self) -> GameStatus {
        self.status.borrow().clone()
    }

    /// Follow every status change.
    pub fn watch(&self) -> watch::Receiver<GameStatus> {
        self.status.subscribe()
    }

    /// Clear the message about the last job or game.
    pub fn dismiss_message(&self) {
        self.status.send_if_modified(|status| {
            let empty = GameStatus::new(status.activity.clone(), status.instance.clone());
            let had_message = *status != empty;
            *status = empty;
            had_message
        });
    }

    fn current(&self) -> MutexGuard<'_, Option<CancellationToken>> {
        self.current.lock().unwrap_or_else(PoisonError::into_inner)
    }

    fn set(&self, activity: Activity) {
        self.status.send_if_modified(|status| {
            let changed = status.activity != activity;
            status.activity = activity;
            changed
        });
    }

    /// Claim the launcher for a job, or say what it is busy with.
    fn begin(self: &Arc<Self>, activity: Activity, instance: Option<String>) -> Result<Job> {
        let mut current = self.current();
        if current.is_some() {
            return Err(CoreError::Invalid(match &self.status.borrow().activity {
                Activity::Running { .. } => "Minecraft is running. Close it first.".to_string(),
                _ => "The launcher is still busy. Wait for it to finish, or cancel it.".to_string(),
            }));
        }
        let cancel = CancellationToken::new();
        *current = Some(cancel.clone());
        drop(current);
        self.status.send_replace(GameStatus::new(activity, instance));
        Ok(Job { game: Arc::clone(self), cancel })
    }

    /// Run a job in the background and keep its error for the interface.
    fn run<F>(
        self: &Arc<Self>,
        first: Activity,
        instance: Option<String>,
        work: impl FnOnce(Arc<Self>, CancellationToken) -> F,
    ) -> Result<()>
    where
        F: Future<Output = Result<()>> + Send + 'static,
    {
        let job = self.begin(first, instance)?;
        let work = work(Arc::clone(self), job.cancel.clone());
        tokio::spawn(async move {
            match work.await {
                Ok(()) => {}
                Err(CoreError::Cancelled) => tracing::info!("cancelled"),
                Err(error) => {
                    tracing::warn!("{error}");
                    job.game.status.send_modify(|status| status.error = Some(error.to_string()));
                }
            }
            // Stops anything the job left running.
            job.cancel.cancel();
        });
        Ok(())
    }

    /// Look for a game that is running although this launcher didn't start it, and watch it like its
    /// own: the launcher was closed and opened again, or a second one is open.
    pub fn find_running(self: &Arc<Self>) {
        if self.current().is_some() {
            return;
        }
        let Some(note) = GameNote::load(&self.data) else { return };
        if !note.is_running() {
            // Nobody saw it end, but its last words have a date.
            let ended = std::fs::metadata(&note.log).ok().and_then(|meta| fsutil::modified_unix(&meta));
            self.count_time(note.instance.as_ref(), note.started_at, ended.unwrap_or(0));
            note.delete(&self.data);
            return;
        }
        tracing::info!("Minecraft {} is still running, process {}", note.version, note.pid);
        let (version, pid, started_at) = (note.version.clone(), note.pid, note.started_at);
        let client_mod = note.client_mod.as_ref().map(|_| ModStatus::Starting);
        let running = Activity::Running { version, pid, started_at, closing: false, client_mod };
        // It only fails if another job was faster.
        let instance = note.instance.as_ref().map(|instance| instance.id.clone());
        let _ = self.run(running, instance, |this, kill| async move { this.watch_running(note, &kill).await });
    }

    /// Install, repair or update a version. Returns at once; follow the status for progress.
    pub fn install(self: &Arc<Self>, options: InstallOptions, clean_up: bool) -> Result<()> {
        self.find_running();
        self.run(Activity::Checking { version: options.version.clone() }, None, |this, cancel| async move {
            let game = this.prepare(&options, &cancel).await?;
            tracing::info!("Minecraft {} is ready: {:?}", options.version, game.outcome);
            if clean_up {
                let installer = this.installer.clone();
                let _ = tokio::task::spawn_blocking(move || installer.remove_unused_files()).await;
            }
            let Outcome { kept, added, repaired, downloaded_bytes } = game.outcome;
            let (version, files) = (options.version, kept + added + repaired);
            let report = JobReport::Installed { version, files, added, repaired, downloaded_bytes };
            this.status.send_modify(|status| status.report = Some(report));
            Ok(())
        })
    }

    /// Remove a version. Returns at once.
    pub fn remove(self: &Arc<Self>, version: String) -> Result<()> {
        self.find_running();
        self.run(Activity::Removing { version: version.clone() }, None, |this, _| async move {
            let installer = this.installer.clone();
            let name = version.clone();
            let freed_bytes = tokio::task::spawn_blocking(move || installer.remove(&name))
                .await
                .map_err(|e| CoreError::Invalid(format!("Removing Minecraft {version} failed: {e}")))??;
            tracing::info!("removed Minecraft {version}, {} MB freed", freed_bytes / 1_000_000);
            this.status.send_modify(|status| status.report = Some(JobReport::Removed { version, freed_bytes }));
            Ok(())
        })
    }

    /// Install or check a version, then start it. `player` runs at the same time as the file check,
    /// so signing in doesn't add to the waiting time. Returns at once.
    pub fn play<P>(self: &Arc<Self>, options: PlayOptions, player: P) -> Result<()>
    where
        P: Future<Output = Result<Player>> + Send + 'static,
    {
        self.find_running();
        let version = options.install.version.clone();
        let id = options.instance.as_ref().map(|instance| instance.id.clone());
        self.run(Activity::Checking { version: version.clone() }, id, |this, cancel| async move {
            let player = async {
                tokio::select! {
                    player = player => player,
                    () = cancel.cancelled() => Err(CoreError::Cancelled),
                }
            };
            let (game, player) = tokio::try_join!(this.prepare(&options.install, &cancel), player)?;

            // Read only now, so changes made during a long download count.
            let instance = options.instance;
            let settings = own_settings(&this.settings.borrow(), instance.as_ref());
            let kept_logs = settings.launcher.kept_logs;
            let data = this.data_for(instance.as_ref());
            let memory_mb = settings.effective_max_memory_mb(this.total_memory_mb);
            let (client_mod, platform) = (options.client_mod, this.installer.platform());
            let command =
                launch::command_line(&game, &player, &settings, memory_mb, client_mod.as_ref(), &data, platform)?;
            let line = if client_mod.is_some() { this.account_line.address().await } else { None };
            let write = move || {
                launch::write_options(&game, &settings, &data)?;
                client_mod.map_or(Ok(()), |client_mod| client_mod.prepare(&settings, memory_mb, line.as_ref(), &data))
            };
            tokio::task::spawn_blocking(write)
                .await
                .map_err(|e| CoreError::Invalid(format!("Saving the game's options failed: {e}")))??;
            if cancel.is_cancelled() {
                return Err(CoreError::Cancelled);
            }
            this.run_game(version, client_mod, instance, kept_logs, &command, &cancel).await
        })
    }

    /// [`Installer::prepare`] with progress reports.
    async fn prepare(&self, options: &InstallOptions, cancel: &CancellationToken) -> Result<crate::install::ReadyGame> {
        let counters = Arc::<Counters>::default();
        let work = self.installer.prepare(options, &counters, cancel);
        tokio::pin!(work);
        let mut tick = tokio::time::interval(PROGRESS_INTERVAL);
        let mut speed = Speed::default();
        loop {
            tokio::select! {
                result = &mut work => return result,
                _ = tick.tick() => {}
            }
            let files_total = counters.files_total.load(Ordering::Relaxed);
            if files_total > 0 {
                let bytes_done = counters.bytes_done.load(Ordering::Relaxed);
                let progress = Progress {
                    files_done: counters.files_done.load(Ordering::Relaxed),
                    files_total,
                    bytes_done,
                    bytes_total: counters.bytes_total.load(Ordering::Relaxed),
                    bytes_per_second: speed.update(Instant::now(), bytes_done),
                };
                self.set(Activity::Downloading { version: options.version.clone(), progress });
            }
        }
    }

    async fn run_game(
        &self,
        version: String,
        client_mod: Option<ClientMod>,
        instance: Option<Instance>,
        kept_logs: u32,
        command: &launch::CommandLine,
        kill: &CancellationToken,
    ) -> Result<()> {
        let mut running = launch::start(command, kept_logs, &self.data)?;
        let client_mod = client_mod.map(|client_mod| client_mod.version);
        tracing::info!("Minecraft {version} started, process {}, client mod: {client_mod:?}", running.pid);
        self.installer.mark_played(&version);
        if let Some(instance) = &instance {
            self.instances.started(&instance.id);
        }
        let mod_version = client_mod.map(str::to_string);
        let note = GameNote::new(version.clone(), mod_version, running.pid, running.log.clone(), instance.clone());
        if let Some(note) = &note {
            note.save(&self.data);
        }
        let started_at = fsutil::unix_now();
        self.set(Activity::Running {
            version: version.clone(),
            pid: running.pid,
            started_at,
            closing: false,
            client_mod: client_mod.map(|_| ModStatus::Starting),
        });

        let clock = Instant::now();
        let ended = async {
            tokio::select! {
                ended = running.process.wait() => ended,
                () = kill.cancelled() => {
                    tracing::info!("ending Minecraft by force");
                    let _ = running.process.start_kill();
                    running.process.wait().await
                }
            }
        };
        let ended = until(ended, self.follow_mod(client_mod, instance.as_ref())).await;
        // The same time as in the note, which another launcher may count with.
        let started_at = note.as_ref().map_or(started_at, |note| note.started_at);
        self.count_time(instance.as_ref(), started_at, started_at + clock.elapsed().as_secs());
        if let Some(note) = &note {
            note.delete(&self.data);
        }
        let ended = ended.map_err(|e| CoreError::Invalid(format!("Lost track of the running game: {e}")))?;
        let crashed = !ended.success() && !self.asked_to_close() && !kill.is_cancelled();
        let report = if crashed { launch::crash_report(&command.folder, running.pid, running.started) } else { None };
        self.game_ended(GameExit {
            version,
            crashed,
            code: ended.code(),
            seconds: clock.elapsed().as_secs(),
            log: running.log.display().to_string(),
            crash_report: report.map(|path| path.display().to_string()),
            client_mod: self.mod_status(),
        });
        Ok(())
    }

    /// Watch a game that isn't a child of this process: the system won't say when it ends, or how.
    async fn watch_running(&self, note: GameNote, kill: &CancellationToken) -> Result<()> {
        let ended = async {
            let mut forced = false;
            while note.is_running() {
                tokio::select! {
                    () = tokio::time::sleep(RUNNING_CHECK_INTERVAL) => {}
                    () = kill.cancelled(), if !forced => {
                        tracing::info!("ending Minecraft by force");
                        forced = true;
                        launch::end_by_force(note.pid);
                        tokio::time::sleep(Duration::from_millis(100)).await;
                    }
                }
            }
            forced
        };
        let forced = until(ended, self.follow_mod(note.client_mod.as_deref(), note.instance.as_ref())).await;
        self.count_time(note.instance.as_ref(), note.started_at, fsutil::unix_now());
        note.delete(&self.data);
        // Only a report can tell that it crashed.
        let started = SystemTime::UNIX_EPOCH + Duration::from_secs(note.started_at);
        let report = if forced || self.asked_to_close() {
            None
        } else {
            launch::crash_report(&self.data_for(note.instance.as_ref()).game_dir(), note.pid, started)
        };
        self.game_ended(GameExit {
            version: note.version,
            crashed: report.is_some(),
            code: None,
            seconds: fsutil::unix_now().saturating_sub(note.started_at),
            log: note.log.display().to_string(),
            crash_report: report.map(|path| path.display().to_string()),
            client_mod: self.mod_status(),
        });
        Ok(())
    }

    /// Follow the client mod in the running game: wait for its answer, then tell it about changed
    /// settings.
    async fn follow_mod(&self, version: Option<&str>, instance: Option<&Instance>) {
        let Some(version) = version else { return };
        let answer = loop {
            match client_mod::status(version, &self.data).await {
                ModStatus::Starting => tokio::time::sleep(MOD_CHECK_INTERVAL).await,
                answer => break answer,
            }
        };
        tracing::info!("the client mod {version} answered: {answer:?}");
        let fits = matches!(answer, ModStatus::Ready { .. });
        self.status.send_modify(|status| {
            if let Activity::Running { client_mod, .. } = &mut status.activity {
                *client_mod = Some(answer);
            }
        });
        if !fits {
            return;
        }
        let mut settings = self.settings.clone();
        loop {
            // The first time, this catches what changed while the game was loading.
            let current = settings.borrow_and_update().clone();
            if let Err(e) = self.tell_mod(version.to_string(), current, instance).await {
                tracing::warn!("the running game doesn't get the new settings: {e}");
            }
            if settings.changed().await.is_err() {
                return;
            }
        }
    }

    async fn tell_mod(&self, version: String, settings: Settings, instance: Option<&Instance>) -> Result<()> {
        let settings = own_settings(&settings, instance);
        let memory_mb = settings.effective_max_memory_mb(self.total_memory_mb);
        let data = self.data_for(instance);
        let line = self.account_line.address().await;
        let tell = move || {
            if client_mod::tell(&version, &settings, memory_mb, line.as_ref(), &data)? {
                tracing::info!("told the client mod the new settings");
                launch::options_changed_live(&settings, &data)?;
            }
            Ok(())
        };
        tokio::task::spawn_blocking(tell).await.map_err(|e| CoreError::Invalid(e.to_string()))?
    }

    /// The data folder with the game folder of an instance.
    fn data_for(&self, instance: Option<&Instance>) -> DataDir {
        instance.map_or_else(|| self.data.clone(), |instance| self.data.with_game_folder(&instance.folder))
    }

    fn count_time(&self, instance: Option<&Instance>, started_at: u64, ended_at: u64) {
        if let Some(instance) = instance {
            self.instances.played(&instance.id, started_at, ended_at.saturating_sub(started_at));
        }
    }

    fn mod_status(&self) -> Option<ModStatus> {
        match &self.status.borrow().activity {
            Activity::Running { client_mod, .. } => client_mod.clone(),
            _ => None,
        }
    }

    fn asked_to_close(&self) -> bool {
        matches!(self.status.borrow().activity, Activity::Running { closing: true, .. })
    }

    fn game_ended(&self, exit: GameExit) {
        let code = exit.code.map_or("unknown".to_string(), |code| code.to_string());
        tracing::info!("Minecraft ended after {} s, exit code {code}, crashed: {}", exit.seconds, exit.crashed);
        self.status.send_modify(|status| status.last_exit = Some(exit));
    }

    /// Stop a running install. Finished downloads are kept. The game isn't affected.
    pub fn cancel_install(&self) {
        if matches!(self.status.borrow().activity, Activity::Checking { .. } | Activity::Downloading { .. })
            && let Some(cancel) = self.current().as_ref()
        {
            cancel.cancel();
        }
    }

    /// Ask the game to close, which saves the world. With `force` it ends at once and unsaved
    /// progress is lost.
    pub fn stop(&self, force: bool) {
        let Activity::Running { pid, .. } = self.status.borrow().activity else { return };
        if !force && launch::ask_to_close(pid) {
            self.status.send_modify(|status| {
                if let Activity::Running { closing, .. } = &mut status.activity {
                    *closing = true;
                }
            });
        } else if force && let Some(kill) = self.current().as_ref() {
            kill.cancel();
        }
    }
}

fn own_settings(settings: &Settings, instance: Option<&Instance>) -> Settings {
    instance.map_or_else(|| settings.clone(), |instance| instance.choices.apply(settings))
}

/// Do `meanwhile` until `end` is over. It may also be done earlier.
async fn until<T>(end: impl Future<Output = T>, meanwhile: impl Future<Output = ()>) -> T {
    let meanwhile = async {
        meanwhile.await;
        pending().await
    };
    tokio::select! {
        result = end => result,
        never = meanwhile => never,
    }
}

/// Download speed over the last few seconds.
#[derive(Debug, Default)]
struct Speed {
    samples: VecDeque<(Instant, u64)>,
}

impl Speed {
    fn update(&mut self, now: Instant, bytes: u64) -> u64 {
        self.samples.push_back((now, bytes));
        while self.samples.len() > 2 && now.duration_since(self.samples[0].0) > SPEED_WINDOW {
            self.samples.pop_front();
        }
        let (since, first) = self.samples[0];
        let seconds = now.duration_since(since).as_secs_f64();
        // A failed download takes its bytes back, so the total can also go down.
        if seconds > 0.0 { (bytes.saturating_sub(first) as f64 / seconds) as u64 } else { 0 }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn speed_is_an_average_of_the_last_seconds() {
        let start = Instant::now();
        let at = |ms| start + Duration::from_millis(ms);
        let mut speed = Speed::default();
        assert_eq!(speed.update(at(0), 0), 0);
        assert_eq!(speed.update(at(1000), 1_000), 1_000);
        // Fast for a long time: the slow start no longer counts.
        for second in 2..=10 {
            speed.update(at(second * 1000), second * 5_000);
        }
        assert_eq!(speed.update(at(11_000), 55_000), 5_000);
        assert_eq!(speed.update(at(11_100), 0), 0, "bytes taken back after a failed download");
    }

    #[test]
    fn the_status_is_flat_for_the_interface() {
        let progress = Progress { files_done: 1, files_total: 2, bytes_done: 3, bytes_total: 4, bytes_per_second: 5 };
        let activity = Activity::Downloading { version: "26.4.1".into(), progress };
        assert_eq!(
            serde_json::to_value(activity).unwrap(),
            serde_json::json!({
                "state": "downloading", "version": "26.4.1", "files_done": 1, "files_total": 2,
                "bytes_done": 3, "bytes_total": 4, "bytes_per_second": 5
            })
        );
    }
}

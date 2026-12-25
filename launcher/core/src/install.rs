//! Installing a Minecraft version, with or without Fabric: which files it needs, getting them, and
//! keeping track of what is installed.

use std::collections::HashSet;
use std::path::{Path, PathBuf};
use std::sync::Arc;

use potent_shared::paths::DataDir;
use serde::{Deserialize, Serialize};
use tokio_util::sync::CancellationToken;

use crate::downloads::{Check, Counters, Downloader, Outcome, RemoteFile, VerifiedFiles};
use crate::endpoints::Endpoints;
use crate::error::{CoreError, Result};
use crate::fabric::{self, FabricProfile};
use crate::fsutil;
use crate::http::Http;
use crate::java;
use crate::java_runtime::{self, RuntimePlan};
use crate::rules::Platform;
use crate::version_json::{self, AssetIndex, AssetIndexRef, JavaVersion, ResolvedVersion, VersionFile};
use crate::versions::{self, folder_name};

const RECORD_FILE: &str = "install.json";

/// Which Fabric Loader to install.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum FabricChoice {
    /// Keep the loader that is installed for this version; the newest stable one if there is none.
    Keep,
    /// The same, but not a loader that is older than this.
    AtLeast(&'static str),
    /// Move to the newest stable loader.
    Newest,
}

#[derive(Debug, Clone)]
pub struct InstallOptions {
    /// Minecraft version id.
    pub version: String,
    /// `None` for plain Minecraft.
    pub fabric: Option<FabricChoice>,
    /// The user's own Java program. `None` uses Mojang's runtime for the version.
    pub java: Option<String>,
    /// A runtime of Mojang's and its major version, for mods that need a newer one than the game.
    pub least_java: Option<(&'static str, u32)>,
    pub check: Check,
}

/// An installed version, saved as `install.json` in its folder.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct InstallRecord {
    pub version: String,
    pub kind: String,
    /// The installed Fabric Loader version, if any. Plain Minecraft can be played either way.
    pub fabric_loader: Option<String>,
    /// False from the start of an install until every file has been checked.
    pub complete: bool,
    /// Unix seconds.
    pub installed_at: u64,
    pub last_played: Option<u64>,
    /// Size of all the files it uses, including ones it shares with other versions.
    pub size_bytes: u64,
    /// `component/version` of the Java runtime it uses. `None` with the user's own Java.
    pub java_runtime: Option<String>,
}

/// A version that is ready to start.
#[derive(Debug, Clone)]
pub struct ReadyGame {
    pub resolved: ResolvedVersion,
    pub java: PathBuf,
    /// The user chose this Java, so it may not know every flag Mojang recommends.
    pub java_is_custom: bool,
    pub fabric_loader: Option<String>,
    pub outcome: Outcome,
}

enum JavaPlan {
    Mojang(RuntimePlan),
    Own(PathBuf),
}

/// What has to be on disk for a version, worked out before the big downloads.
struct Plan {
    resolved: ResolvedVersion,
    java: JavaPlan,
    files: Vec<RemoteFile>,
    record: InstallRecord,
}

#[derive(Debug, Clone)]
pub struct Installer {
    data: DataDir,
    http: Http,
    endpoints: Endpoints,
    platform: Platform,
    downloader: Downloader,
    verified: Arc<VerifiedFiles>,
}

impl Installer {
    pub fn new(data: DataDir, http: Http, endpoints: Endpoints, client: reqwest::Client) -> Self {
        let list = data.cache_dir().join("verified-files.json");
        let verified = Arc::new(VerifiedFiles::load(list, data.root().to_path_buf()));
        Self {
            downloader: Downloader::new(client, Arc::clone(&verified)),
            platform: Platform::current(),
            data,
            http,
            endpoints,
            verified,
        }
    }

    pub fn downloader(&self) -> &Downloader {
        &self.downloader
    }

    pub fn platform(&self) -> &Platform {
        &self.platform
    }

    fn folder(&self, version: &str) -> PathBuf {
        self.data.versions_dir().join(folder_name(version))
    }

    /// Only one launcher may change the installed files at a time. The lock ends with the returned
    /// file, or with the program.
    fn lock(&self) -> Result<Option<std::fs::File>> {
        let path = self.data.root().join("install.lock");
        // Windows refuses to lock a file that was opened only to append to it.
        let file = std::fs::File::options().create(true).truncate(false).read(true).write(true).open(&path);
        match file.map_err(|e| CoreError::io(&path, e)).map(|file| (file.try_lock(), file))? {
            (Ok(()), file) => Ok(Some(file)),
            (Err(std::fs::TryLockError::WouldBlock), _) => Err(CoreError::Invalid(
                "Another Potent Client window is changing the installed versions. Try again when it is done.".into(),
            )),
            (Err(std::fs::TryLockError::Error(e)), _) => {
                tracing::warn!("can't lock {}: {e}", path.display());
                Ok(None)
            }
        }
    }

    /// Install a version, or repair or update it, so that every file it needs is there and correct.
    /// With nothing to do this takes a fraction of a second, so it also runs before every start.
    pub async fn prepare(
        &self,
        options: &InstallOptions,
        counters: &Arc<Counters>,
        cancel: &CancellationToken,
    ) -> Result<ReadyGame> {
        let _lock = self.lock()?;
        let folder = self.folder(&options.version);
        let previous = InstallRecord::load(&folder);
        let plan = tokio::select! {
            plan = self.plan(options, previous.as_ref(), &folder, cancel) => plan?,
            () = cancel.cancelled() => return Err(CoreError::Cancelled),
        };
        let Plan { resolved, java, files, mut record } = plan;
        if !record.complete {
            // Written first, so an interrupted install is recognised as one.
            record.save(&folder)?;
        }

        let outcome = self.downloader.ensure(files, options.check, counters, cancel).await?;
        let java_path = match java {
            JavaPlan::Own(path) => path,
            JavaPlan::Mojang(runtime) => {
                let path = runtime.java.clone();
                blocking(move || runtime.finish()).await?;
                path
            }
        };
        record.complete = true;
        if previous.as_ref() != Some(&record) {
            record.save(&folder)?;
        }
        Ok(ReadyGame {
            fabric_loader: options.fabric.and(record.fabric_loader),
            resolved,
            java: java_path,
            java_is_custom: options.java.is_some(),
            outcome,
        })
    }

    /// Work out what a version needs. Only small files are downloaded here.
    async fn plan(
        &self,
        options: &InstallOptions,
        previous: Option<&InstallRecord>,
        folder: &Path,
        cancel: &CancellationToken,
    ) -> Result<Plan> {
        let file = self.version_file(&options.version, folder).await?;
        let (loader, profile) = match options.fabric {
            Some(choice) => {
                let (loader, profile) = self.fabric_profile(&file.id, choice, previous, folder).await?;
                (Some(loader), Some(profile))
            }
            // Playing without Fabric once doesn't uninstall it.
            None => (previous.and_then(|record| record.fabric_loader.clone()), None),
        };
        let mut resolved = version_json::resolve(&file, profile.as_ref(), &self.data, &self.platform)?;
        if let Some((component, major_version)) =
            options.least_java.filter(|least| least.1 > resolved.java.major_version)
        {
            resolved.java = JavaVersion { component: component.to_string(), major_version };
        }
        let (index, java) = tokio::try_join!(
            self.asset_index(&resolved.asset_index, options.check, cancel),
            self.java(&resolved.java, options.java.as_deref())
        )?;

        let (index, index_file) = index;
        let mut files = resolved.class_path.clone();
        files.push(index_file);
        files.extend(index.files(&self.data, &self.endpoints.assets)?);
        let mut java_runtime = None;
        if let JavaPlan::Mojang(runtime) = &java {
            files.extend(runtime.files.iter().cloned());
            java_runtime = Some(format!("{}/{}", resolved.java.component, runtime.version));
        }
        let record = InstallRecord {
            version: file.id,
            kind: file.kind,
            fabric_loader: loader,
            complete: previous.is_some_and(|record| record.complete),
            installed_at: previous.map_or_else(fsutil::unix_now, |record| record.installed_at),
            last_played: previous.and_then(|record| record.last_played),
            size_bytes: files.iter().filter_map(|f| f.size).sum(),
            java_runtime,
        };
        Ok(Plan { resolved, java, files, record })
    }

    /// The version file, from disk when Mojang's list says it is current, or when offline.
    async fn version_file(&self, id: &str, folder: &Path) -> Result<VersionFile> {
        let path = folder.join(format!("{}.json", folder_name(id)));
        let saved = tokio::fs::read(&path).await.ok();
        let entry = match versions::fetch_manifest(&self.http, &self.endpoints, false).await {
            Ok(manifest) => manifest.data.find(id)?.clone(),
            // Offline, without even an old list. An installed version doesn't need it.
            Err(error) => {
                let file = saved.as_deref().and_then(|bytes| serde_json::from_slice(bytes).ok());
                return file.ok_or(error);
            }
        };
        if !entry.supported() {
            return Err(CoreError::Invalid(format!(
                "This launcher installs Minecraft 1.21.11 and newer. {id} is older."
            )));
        }
        if let Some(bytes) = saved.filter(|bytes| fsutil::sha1_hex(bytes).eq_ignore_ascii_case(&entry.sha1))
            && let Ok(file) = serde_json::from_slice(&bytes)
        {
            return Ok(file);
        }
        let bytes = self.http.get_checked(&entry.url, &entry.sha1).await?;
        let file: VersionFile = serde_json::from_slice(&bytes)
            .map_err(|e| CoreError::Parse { what: entry.url.clone(), message: e.to_string() })?;
        if file.id != id {
            return Err(CoreError::Parse { what: entry.url, message: format!("it describes {} instead", file.id) });
        }
        write(path, bytes).await?;
        Ok(file)
    }

    /// The Fabric profile and its loader version, from disk when that loader is already installed.
    async fn fabric_profile(
        &self,
        game: &str,
        choice: FabricChoice,
        previous: Option<&InstallRecord>,
        folder: &Path,
    ) -> Result<(String, FabricProfile)> {
        let installed = previous.and_then(|record| record.fabric_loader.clone());
        let loader = match (choice, installed) {
            (FabricChoice::Keep, Some(loader)) => loader,
            (FabricChoice::AtLeast(needed), Some(loader)) if !versions::is_older(&loader, needed) => loader,
            _ => versions::newest_fabric_loader(&self.http, &self.endpoints, game).await?,
        };
        let path = fabric_file(folder, &loader);
        if let Some(profile) =
            tokio::fs::read(&path).await.ok().and_then(|bytes| serde_json::from_slice::<FabricProfile>(&bytes).ok())
        {
            return Ok((loader, profile));
        }
        let profile = fabric::fetch_profile(&self.http, &self.endpoints, game, &loader).await?;
        let json = serde_json::to_vec_pretty(&profile)
            .map_err(|e| CoreError::Invalid(format!("Could not save Fabric's profile: {e}")))?;
        write(path, json).await?;
        Ok((loader, profile))
    }

    fn index_file(&self, index: &AssetIndexRef) -> RemoteFile {
        RemoteFile {
            url: index.url.clone(),
            path: self.data.assets_dir().join("indexes").join(format!("{}.json", folder_name(&index.id))),
            sha1: index.sha1.clone(),
            size: Some(index.size),
            executable: false,
        }
    }

    async fn asset_index(
        &self,
        reference: &AssetIndexRef,
        check: Check,
        cancel: &CancellationToken,
    ) -> Result<(AssetIndex, RemoteFile)> {
        let file = self.index_file(reference);
        self.downloader.ensure(vec![file.clone()], check, &Arc::default(), cancel).await?;
        Ok((read_asset_index(&file.path)?, file))
    }

    async fn java(&self, needed: &JavaVersion, own: Option<&str>) -> Result<JavaPlan> {
        let major = needed.major_version;
        if let Some(path) = own {
            let install = java::inspect(Path::new(path), "chosen").await?;
            if install.major < major {
                return Err(CoreError::Invalid(format!(
                    "This needs Java {major}, but the Java chosen in Settings is version {}. \
                     Choose a newer one, or switch Java to Automatic.",
                    install.major
                )));
            }
            return Ok(JavaPlan::Own(PathBuf::from(path)));
        }
        let plan =
            java_runtime::plan(&self.http, &self.endpoints, &self.data, &self.platform, &needed.component).await?;
        if let Some(plan) = plan {
            return Ok(JavaPlan::Mojang(plan));
        }
        // Mojang has no Java for this kind of computer (ARM Linux, for example).
        let installs = java::detect().await;
        let found = installs.iter().filter(|java| java.major >= major).min_by_key(|java| java.major);
        found.map(|java| JavaPlan::Own(PathBuf::from(&java.path))).ok_or_else(|| {
            CoreError::Invalid(format!(
                "Mojang offers no Java for this kind of computer. Install Java {major}, then press Play again."
            ))
        })
    }

    /// Installed versions, most recently played or installed first.
    pub fn installed(&self) -> Vec<InstallRecord> {
        let mut records: Vec<InstallRecord> = std::fs::read_dir(self.data.versions_dir())
            .into_iter()
            .flatten()
            .flatten()
            .filter_map(|entry| InstallRecord::load(&entry.path()))
            .collect();
        records.sort_by_key(|r| std::cmp::Reverse(r.last_played.unwrap_or(0).max(r.installed_at)));
        records
    }

    pub fn mark_played(&self, version: &str) {
        let folder = self.folder(version);
        if let Some(mut record) = InstallRecord::load(&folder) {
            record.last_played = Some(fsutil::unix_now());
            if let Err(e) = record.save(&folder) {
                tracing::warn!("{e}");
            }
        }
    }

    /// Remove a version and every shared file no other installed version uses. Worlds, settings and
    /// mods are not touched. Returns the number of bytes freed.
    pub fn remove(&self, version: &str) -> Result<u64> {
        let _lock = self.lock()?;
        let folder = self.folder(version);
        if InstallRecord::load(&folder).is_none() {
            return Err(CoreError::Invalid(format!("Minecraft {version} is not installed.")));
        }
        // Moving it away first makes the removal all or nothing.
        let doomed = self.data.versions_dir().join(format!(".removing-{}", folder_name(version)));
        let mut freed = 0;
        if doomed.exists() {
            std::fs::remove_dir_all(&doomed).map_err(|e| CoreError::io(&doomed, e))?;
        }
        std::fs::rename(&folder, &doomed).map_err(|e| CoreError::io(&folder, e))?;
        for path in [doomed, self.data.natives_dir().join(folder_name(version))] {
            freed += folder_size(&path);
            if path.exists() {
                std::fs::remove_dir_all(&path).map_err(|e| CoreError::io(&path, e))?;
            }
        }
        freed += self.remove_unused_files();
        self.verified.forget_missing();
        self.verified.save();
        Ok(freed)
    }

    /// Delete libraries, assets and Java runtimes that no installed version uses. If anything about
    /// an installed version can't be read, nothing is deleted: keeping too much is harmless.
    pub fn remove_unused_files(&self) -> u64 {
        let mut used: HashSet<PathBuf> = HashSet::new();
        let mut runtimes: HashSet<PathBuf> = HashSet::new();
        for record in self.installed() {
            match self.files_of(&record) {
                Ok(files) => used.extend(files),
                Err(e) => {
                    tracing::warn!("keeping unused files, because {} can't be read: {e}", record.version);
                    return 0;
                }
            }
            if let Some((component, version)) = record.java_runtime.as_deref().and_then(|name| name.split_once('/')) {
                runtimes.insert(self.data.runtimes_dir().join(folder_name(component)).join(folder_name(version)));
            }
        }
        let mut freed = 0;
        for folder in
            [self.data.libraries_dir(), self.data.assets_dir().join("objects"), self.data.assets_dir().join("indexes")]
        {
            freed += remove_files_except(&folder, &used);
        }
        for component in sub_folders(&self.data.runtimes_dir()) {
            for runtime in sub_folders(&component) {
                if !runtimes.contains(&runtime) {
                    let size = folder_size(&runtime);
                    match std::fs::remove_dir_all(&runtime) {
                        Ok(()) => freed += size,
                        Err(e) => tracing::warn!("could not remove {}: {e}", runtime.display()),
                    }
                }
            }
            // Fails, harmlessly, unless it is empty.
            let _ = std::fs::remove_dir(&component);
        }
        freed
    }

    /// Every shared file an installed version uses, from its saved version files.
    fn files_of(&self, record: &InstallRecord) -> Result<Vec<PathBuf>> {
        let folder = self.folder(&record.version);
        let file: VersionFile = read_json(&folder.join(format!("{}.json", folder_name(&record.version))))?;
        let fabric: Option<FabricProfile> = match &record.fabric_loader {
            Some(loader) => Some(read_json(&fabric_file(&folder, loader))?),
            None => None,
        };
        let mut paths = Vec::new();
        // Fabric can replace one of Mojang's libraries; keep both, so switching loaders is instant.
        for profile in [None, fabric.as_ref()] {
            let resolved = version_json::resolve(&file, profile, &self.data, &self.platform)?;
            paths.extend(resolved.class_path.into_iter().map(|f| f.path));
        }
        let reference = file
            .asset_index
            .as_ref()
            .ok_or_else(|| CoreError::Invalid(format!("The version file of {} lists no assets.", record.version)))?;
        let index = self.index_file(reference);
        if index.path.exists() || record.complete {
            let objects = read_asset_index(&index.path)?.files(&self.data, &self.endpoints.assets)?;
            paths.extend(objects.into_iter().map(|f| f.path));
        }
        paths.push(index.path);
        Ok(paths)
    }
}

impl InstallRecord {
    fn load(folder: &Path) -> Option<Self> {
        let bytes = std::fs::read(folder.join(RECORD_FILE)).ok()?;
        serde_json::from_slice(&bytes)
            .inspect_err(|e| tracing::warn!("{} can't be read: {e}", folder.join(RECORD_FILE).display()))
            .ok()
    }

    fn save(&self, folder: &Path) -> Result<()> {
        let path = folder.join(RECORD_FILE);
        let json = serde_json::to_vec_pretty(self)
            .map_err(|e| CoreError::Invalid(format!("Could not save the install record: {e}")))?;
        fsutil::write_atomic(&path, &json).map_err(|e| CoreError::io(&path, e))
    }
}

fn fabric_file(folder: &Path, loader: &str) -> PathBuf {
    folder.join(format!("fabric-{}.json", folder_name(loader)))
}

fn read_json<T: serde::de::DeserializeOwned>(path: &Path) -> Result<T> {
    let bytes = std::fs::read(path).map_err(|e| CoreError::io(path, e))?;
    serde_json::from_slice(&bytes)
        .map_err(|e| CoreError::Parse { what: path.display().to_string(), message: e.to_string() })
}

fn read_asset_index(path: &Path) -> Result<AssetIndex> {
    read_json(path)
}

/// Run file work away from the async threads.
async fn blocking<T: Send + 'static>(work: impl FnOnce() -> Result<T> + Send + 'static) -> Result<T> {
    tokio::task::spawn_blocking(work)
        .await
        .map_err(|e| CoreError::Invalid(format!("The installer stopped unexpectedly: {e}")))?
}

async fn write(path: PathBuf, bytes: Vec<u8>) -> Result<()> {
    blocking(move || fsutil::write_atomic(&path, &bytes).map_err(|e| CoreError::io(&path, e))).await
}

/// Folders directly inside `folder`. Links are not followed.
fn sub_folders(folder: &Path) -> Vec<PathBuf> {
    let entries = std::fs::read_dir(folder).into_iter().flatten().flatten();
    entries.filter(|e| e.file_type().is_ok_and(|t| t.is_dir())).map(|e| e.path()).collect()
}

/// Total size of the files in a folder. Links are not followed.
pub(crate) fn folder_size(folder: &Path) -> u64 {
    let entries = std::fs::read_dir(folder).into_iter().flatten().flatten();
    entries
        .map(|entry| match entry.file_type() {
            Ok(kind) if kind.is_dir() => folder_size(&entry.path()),
            Ok(kind) if kind.is_file() => entry.metadata().map_or(0, |m| m.len()),
            _ => 0,
        })
        .sum()
}

/// Delete every file under `folder` that isn't in `keep`, then folders left empty. Returns the bytes
/// freed. Links are neither followed nor deleted.
fn remove_files_except(folder: &Path, keep: &HashSet<PathBuf>) -> u64 {
    let mut freed = 0;
    for entry in std::fs::read_dir(folder).into_iter().flatten().flatten() {
        let Ok(kind) = entry.file_type() else { continue };
        let path = entry.path();
        if kind.is_dir() {
            freed += remove_files_except(&path, keep);
            // Fails, harmlessly, unless it is empty.
            let _ = std::fs::remove_dir(&path);
        } else if kind.is_file() && !keep.contains(&path) {
            let size = entry.metadata().map_or(0, |m| m.len());
            match std::fs::remove_file(&path) {
                Ok(()) => freed += size,
                Err(e) => tracing::warn!("could not remove {}: {e}", path.display()),
            }
        }
    }
    freed
}

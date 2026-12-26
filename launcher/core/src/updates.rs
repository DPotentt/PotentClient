//! New versions of the launcher itself, which carries the client mod with it.
//!
//! What is new stands in a small file, `latest.json`, with the checksum of every download. Next to it lies its signature
//! (`latest.json.minisig`, the format of minisign). Only the owner of the secret key can make one, and only the public key is in
//! the launcher. So nobody else can make it install something, not even whoever gets into the server the files lie on. Both
//! are made by `tools/release`.
//!
//! The address and the key are put in when a release is built. A build without them never looks for updates.

use std::collections::BTreeMap;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};

use minisign_verify::{PublicKey, Signature};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use tokio::io::AsyncWriteExt;

use crate::error::{CoreError, Result};
use crate::http::{Http, network_error};

/// No launcher will ever be this big.
const MAX_BYTES: u64 = 1024 * 1024 * 1024;

/// Where new versions are announced, and who has to have signed them.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct UpdateSource {
    /// Of `latest.json`.
    pub address: String,
    /// A minisign public key, the line without the comment.
    pub key: String,
}

impl UpdateSource {
    /// What this launcher was built with (`POTENT_UPDATE_URL` and `POTENT_UPDATE_KEY`).
    pub fn built_in() -> Option<Self> {
        Some(Self { address: option_env!("POTENT_UPDATE_URL")?.into(), key: option_env!("POTENT_UPDATE_KEY")?.into() })
    }
}

/// The contents of `latest.json`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Release {
    pub version: String,
    /// What is new, for the player.
    #[serde(default)]
    pub notes: String,
    /// By the name of the package, such as `linux-x86_64-deb`.
    pub files: BTreeMap<String, ReleaseFile>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ReleaseFile {
    pub url: String,
    pub size: u64,
    pub sha256: String,
}

/// How this launcher came onto the computer, which decides how it is replaced.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "snake_case")]
pub enum Package {
    /// A single file that the player put somewhere.
    Portable,
    /// A package of Debian, Ubuntu or Linux Mint. The system asks for the password.
    Deb,
    /// A package for the installer that is in Windows. Up to 0.3.0, it was a program of its own (`setup`).
    Msi,
}

impl Package {
    /// `None` if there is no way to replace it.
    fn of(program: &Path) -> Option<Self> {
        if cfg!(windows) {
            return Some(Self::Msi);
        }
        if program.starts_with("/usr") {
            return Path::new("/var/lib/dpkg/info/potent-client.list").exists().then_some(Self::Deb);
        }
        Some(Self::Portable)
    }

    pub fn name(self) -> String {
        let kind = match self {
            Self::Portable => "portable",
            Self::Deb => "deb",
            Self::Msi => "msi",
        };
        format!("{}-{}-{kind}", std::env::consts::OS, std::env::consts::ARCH)
    }

    fn file_name(self) -> &'static str {
        match self {
            Self::Portable => "potent-client",
            Self::Deb => "potent-client.deb",
            Self::Msi => "potent-client.msi",
        }
    }
}

/// A newer version that can be installed.
#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
pub struct NewVersion {
    pub version: String,
    pub notes: String,
    pub size_bytes: u64,
    pub package: Package,
}

/// What has to happen for the new version to run.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "snake_case")]
pub enum Next {
    /// The new launcher is in place and only has to be started.
    Restart,
    /// An installer has taken over and can only go on when this launcher is closed.
    Close,
}

#[derive(Debug)]
pub struct Updater {
    source: Option<UpdateSource>,
    http: Http,
    client: reqwest::Client,
    folder: PathBuf,
    program: PathBuf,
    current: String,
    loaded: AtomicU64,
    /// Only one update at a time.
    busy: tokio::sync::Mutex<()>,
}

impl Updater {
    /// `folder` is where downloads go, `program` the file that this launcher runs from, and `current` its version.
    pub fn new(
        source: Option<UpdateSource>,
        http: Http,
        client: reqwest::Client,
        folder: PathBuf,
        program: PathBuf,
        current: &str,
    ) -> Self {
        let (loaded, busy) = (AtomicU64::new(0), tokio::sync::Mutex::new(()));
        Self { source, http, client, folder, program, current: current.to_string(), loaded, busy }
    }

    /// Whether this build knows where to look.
    pub fn is_possible(&self) -> bool {
        self.source.is_some()
    }

    /// The file that this launcher runs from, or the newer one in the same place.
    pub fn program(&self) -> &Path {
        &self.program
    }

    /// How many bytes of the running download have arrived.
    pub fn loaded(&self) -> u64 {
        self.loaded.load(Ordering::Relaxed)
    }

    /// Ask for a newer version. Everything without the right signature is refused.
    pub async fn check(&self) -> Result<Option<NewVersion>> {
        Ok(self.newest().await?.map(|(release, file, package)| NewVersion {
            version: release.version,
            notes: release.notes,
            size_bytes: file.size,
            package,
        }))
    }

    async fn newest(&self) -> Result<Option<(Release, ReleaseFile, Package)>> {
        let Some(source) = &self.source else { return Ok(None) };
        let text = self.http.get_text(&source.address).await?;
        let signature = self.http.get_text(&format!("{}.minisig", source.address)).await?;
        verify(&source.key, text.as_bytes(), &signature)?;
        let mut release: Release = serde_json::from_str(&text)
            .map_err(|e| CoreError::Parse { what: source.address.clone(), message: e.to_string() })?;
        if !is_newer(&release.version, &self.current) {
            return Ok(None);
        }
        let Some(package) = Package::of(&self.program) else { return Ok(None) };
        let Some(file) = release.files.remove(&package.name()) else {
            tracing::info!("version {} has no {}", release.version, package.name());
            return Ok(None);
        };
        Ok(Some((release, file, package)))
    }

    /// Download the newest version, compare it with the signed checksum, and put it in place of this one.
    pub async fn install(&self) -> Result<Next> {
        let _alone = self
            .busy
            .try_lock()
            .map_err(|_| CoreError::Invalid("The update is already being installed.".to_string()))?;
        let (release, file, package) = self
            .newest()
            .await?
            .ok_or_else(|| CoreError::Invalid("There is no newer version any more.".to_string()))?;
        tracing::info!("updating from {} to {} ({})", self.current, release.version, package.name());
        let path = self.folder.join(package.file_name());
        self.download(&file, &path).await?;
        let program = self.program.clone();
        let next = tokio::task::spawn_blocking(move || put_in_place(package, &path, &program))
            .await
            .map_err(|e| CoreError::Invalid(format!("Installing the update failed: {e}")))??;
        tracing::info!("version {} is in place, next: {next:?}", release.version);
        Ok(next)
    }

    async fn download(&self, file: &ReleaseFile, path: &Path) -> Result<()> {
        self.loaded.store(0, Ordering::Relaxed);
        if file.size > MAX_BYTES {
            return Err(CoreError::Invalid("The update is too big to be real.".to_string()));
        }
        let io = |e| CoreError::io(path, e);
        tokio::fs::create_dir_all(&self.folder).await.map_err(io)?;
        let mut response = self.client.get(&file.url).send().await.map_err(|e| network_error(&file.url, &e))?;
        if !response.status().is_success() {
            return Err(CoreError::Http { url: file.url.clone(), status: response.status().as_u16() });
        }
        let mut out = tokio::fs::File::create(path).await.map_err(io)?;
        let mut hash = Sha256::new();
        let mut length = 0;
        while let Some(part) = response.chunk().await.map_err(|e| network_error(&file.url, &e))? {
            length += part.len() as u64;
            if length > file.size {
                break;
            }
            hash.update(&part);
            out.write_all(&part).await.map_err(io)?;
            self.loaded.store(length, Ordering::Relaxed);
        }
        out.sync_all().await.map_err(io)?;
        drop(out);
        let actual = hex(&hash.finalize());
        if length != file.size || !actual.eq_ignore_ascii_case(&file.sha256) {
            let _ = tokio::fs::remove_file(path).await;
            return Err(CoreError::Checksum { url: file.url.clone(), expected: file.sha256.clone(), actual });
        }
        Ok(())
    }
}

pub fn hex(bytes: &[u8]) -> String {
    bytes.iter().map(|byte| format!("{byte:02x}")).collect()
}

fn verify(key: &str, bytes: &[u8], signature: &str) -> Result<()> {
    let refuse = |e: minisign_verify::Error| {
        tracing::error!("the news about an update can't be trusted: {e}");
        CoreError::Invalid(
            "The update isn't signed by the makers of Potent Client, so it was refused. Nothing was installed."
                .to_string(),
        )
    };
    let key = PublicKey::from_base64(key).map_err(refuse)?;
    let signature = Signature::decode(signature).map_err(refuse)?;
    key.verify(bytes, &signature, false).map_err(refuse)
}

/// Three numbers. Anything else is no version of ours.
fn numbers(version: &str) -> Option<[u32; 3]> {
    let mut parts = version.split('.').map(|part| part.parse().ok());
    let numbers = [parts.next()??, parts.next()??, parts.next()??];
    parts.next().is_none().then_some(numbers)
}

/// An older version is never offered, even though it was signed once: it may have holes that are known by now.
fn is_newer(offered: &str, current: &str) -> bool {
    matches!((numbers(offered), numbers(current)), (Some(offered), Some(current)) if offered > current)
}

fn put_in_place(package: Package, file: &Path, program: &Path) -> Result<Next> {
    let failed = |e: std::io::Error| CoreError::Invalid(format!("Could not start the installer: {e}"));
    match package {
        Package::Portable => {
            replace(file, program).map_err(|e| {
                CoreError::Invalid(format!(
                    "Potent Client can't replace itself in {}: {e}. You can move the new version there yourself: {}",
                    program.parent().unwrap_or(program).display(),
                    file.display()
                ))
            })?;
            let _ = std::fs::remove_file(file);
            Ok(Next::Restart)
        }
        Package::Deb => {
            let done =
                std::process::Command::new("pkexec").args(["dpkg", "--install"]).arg(file).output().map_err(failed)?;
            match done.status.code() {
                Some(0) => {
                    let _ = std::fs::remove_file(file);
                    Ok(Next::Restart)
                }
                // Told by pkexec: the question was closed, or answered wrongly.
                Some(126 | 127) => Err(CoreError::Cancelled),
                _ => {
                    let said = String::from_utf8_lossy(&done.stderr);
                    Err(CoreError::Invalid(format!("The system could not install the update: {}", said.trim())))
                }
            }
        }
        Package::Msi => {
            // Only a bar with its progress, and start the launcher afterwards. It is the one in Windows' own folder, not another
            // program of that name.
            let windows = std::env::var_os("SystemRoot").unwrap_or_else(|| "C:\\Windows".into());
            std::process::Command::new(Path::new(&windows).join("System32").join("msiexec.exe"))
                .arg("/i")
                .arg(file)
                .args(["/passive", "/norestart", "AUTOLAUNCHAPP=1"])
                .spawn()
                .map_err(failed)?;
            Ok(Next::Close)
        }
    }
}

/// The running program keeps the old file until it ends. There is never a moment without a whole one.
fn replace(file: &Path, program: &Path) -> std::io::Result<()> {
    let new = program.with_extension("new");
    let result = std::fs::copy(file, &new).and_then(|_| {
        // As runnable as the old one.
        std::fs::set_permissions(&new, std::fs::metadata(program)?.permissions())?;
        std::fs::File::open(&new)?.sync_all()?;
        std::fs::rename(&new, program)
    });
    if result.is_err() {
        let _ = std::fs::remove_file(&new);
    }
    result
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_newer_versions_count() {
        assert!(is_newer("0.2.0", "0.1.0") && is_newer("0.10.0", "0.9.9") && is_newer("1.0.0", "0.99.99"));
        for other in ["0.1.0", "0.0.9", "0.2", "0.2.0.1", "0.2.0-beta", "v0.2.0", "", "0.2.x"] {
            assert!(!is_newer(other, "0.1.0"), "{other}");
        }
        assert!(numbers(potent_shared::VERSION).is_some(), "our own version can be compared");
    }

    #[test]
    fn files_of_the_system_are_only_replaced_by_the_system() {
        if cfg!(target_os = "linux") {
            assert_eq!(Package::of(Path::new("/home/me/potent-client")), Some(Package::Portable));
            assert_ne!(Package::of(Path::new("/usr/bin/potent-client")), Some(Package::Portable));
        }
    }
}

//! Finding Java installations and reading their version.

use std::collections::HashSet;
use std::path::{Path, PathBuf};
use std::process::Stdio;
use std::time::Duration;

use serde::Serialize;

use crate::error::{CoreError, Result};

/// How long a `java` program may take to report its version.
const INSPECT_TIMEOUT: Duration = Duration::from_secs(8);
/// Upper bound on how many candidates are inspected.
const MAX_CANDIDATES: usize = 32;

#[derive(Debug, Clone, Serialize, PartialEq, Eq)]
pub struct JavaInstall {
    pub path: String,
    pub version: String,
    pub major: u32,
    pub vendor: Option<String>,
    pub arch: Option<String>,
    /// Where it was found: `JAVA_HOME`, `PATH`, `system`, `Minecraft launcher` or `chosen`.
    pub source: String,
}

/// Major version from a `java.version` string: `1.8.0_402` → 8, `21.0.5` → 21, `25` → 25.
pub fn java_major(version: &str) -> Option<u32> {
    let mut parts = version.split(['.', '_', '-', '+']);
    let first: u32 = parts.next()?.trim().parse().ok()?;
    if first == 1 { parts.next()?.parse().ok() } else { Some(first) }
}

/// Read `java.version`, `java.vendor` and `os.arch` from `-XshowSettings:properties` output.
fn parse_properties(output: &str) -> Option<(String, Option<String>, Option<String>)> {
    let (mut version, mut vendor, mut arch) = (None, None, None);
    for line in output.lines() {
        let Some((key, value)) = line.split_once('=') else { continue };
        let value = Some(value.trim().to_string());
        match key.trim() {
            "java.version" => version = value,
            "java.vendor" => vendor = value,
            "os.arch" => arch = value,
            _ => {}
        }
    }
    Some((version?, vendor, arch))
}

/// Run a `java` program and read its version. Times out instead of hanging.
pub async fn inspect(path: &Path, source: &str) -> Result<JavaInstall> {
    let mut command = tokio::process::Command::new(path);
    command
        .args(["-XshowSettings:properties", "-version"])
        .stdin(Stdio::null())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .kill_on_drop(true);
    #[cfg(windows)]
    command.creation_flags(0x0800_0000); // CREATE_NO_WINDOW: no console window flashes up.

    let child = command.spawn().map_err(|e| CoreError::io(path, e))?;
    let output = tokio::time::timeout(INSPECT_TIMEOUT, child.wait_with_output())
        .await
        .map_err(|_| {
            CoreError::Invalid(format!(
                "{} did not answer within {} seconds.",
                path.display(),
                INSPECT_TIMEOUT.as_secs()
            ))
        })?
        .map_err(|e| CoreError::io(path, e))?;

    let mut text = String::from_utf8_lossy(&output.stderr).into_owned();
    text.push_str(&String::from_utf8_lossy(&output.stdout));
    let not_java = || CoreError::Invalid(format!("{} does not look like a Java runtime.", path.display()));
    let (version, vendor, arch) = parse_properties(&text).ok_or_else(not_java)?;
    let major = java_major(&version).ok_or_else(not_java)?;
    Ok(JavaInstall { path: path.display().to_string(), version, major, vendor, arch, source: source.to_string() })
}

fn exe_name() -> &'static str {
    if cfg!(windows) { "java.exe" } else { "java" }
}

/// Places where Java is commonly installed. Only existing files are returned.
fn candidates() -> Vec<(PathBuf, &'static str)> {
    let mut found = Vec::new();
    let mut add = |path: PathBuf, source: &'static str| {
        if path.is_file() {
            found.push((path, source));
        }
    };

    if let Some(home) = std::env::var_os("JAVA_HOME") {
        add(PathBuf::from(home).join("bin").join(exe_name()), "JAVA_HOME");
    }
    if let Some(path) = std::env::var_os("PATH") {
        for dir in std::env::split_paths(&path) {
            add(dir.join(exe_name()), "PATH");
        }
    }

    let mut roots: Vec<PathBuf> = Vec::new();
    if cfg!(target_os = "linux") {
        roots.extend(["/usr/lib/jvm", "/usr/lib64/jvm", "/opt/java", "/opt/jdk"].map(PathBuf::from));
    }
    if cfg!(target_os = "macos") {
        roots.push(PathBuf::from("/Library/Java/JavaVirtualMachines"));
    }
    if cfg!(windows) {
        for var in ["ProgramFiles", "ProgramFiles(x86)"] {
            if let Some(base) = std::env::var_os(var) {
                let base = PathBuf::from(base);
                for vendor in ["Java", "Eclipse Adoptium", "Microsoft", "Zulu", "BellSoft", "Amazon Corretto"] {
                    roots.push(base.join(vendor));
                }
            }
        }
    }
    for root in roots {
        let Ok(entries) = std::fs::read_dir(&root) else { continue };
        for entry in entries.flatten() {
            add(entry.path().join("bin").join(exe_name()), "system");
            add(entry.path().join("Contents/Home/bin").join(exe_name()), "system");
        }
    }

    // Runtimes downloaded by the official Minecraft launcher: runtime/<component>/<platform>/<component>/bin.
    let minecraft_dir = if cfg!(windows) {
        dirs::config_dir().map(|d| d.join(".minecraft"))
    } else if cfg!(target_os = "macos") {
        dirs::data_dir().map(|d| d.join("minecraft"))
    } else {
        dirs::home_dir().map(|d| d.join(".minecraft"))
    };
    if let Some(Ok(components)) = minecraft_dir.map(|d| std::fs::read_dir(d.join("runtime"))) {
        for component in components.flatten() {
            let Ok(platforms) = std::fs::read_dir(component.path()) else { continue };
            for platform in platforms.flatten() {
                let bin = platform.path().join(component.file_name()).join("bin").join(exe_name());
                add(bin, "Minecraft launcher");
            }
        }
    }
    found
}

/// Find and inspect Java installations, newest major version first. Broken ones are skipped.
pub async fn detect() -> Vec<JavaInstall> {
    let unique = tokio::task::spawn_blocking(|| {
        let mut seen = HashSet::new();
        candidates()
            .into_iter()
            .filter(|(path, _)| seen.insert(std::fs::canonicalize(path).unwrap_or_else(|_| path.clone())))
            .take(MAX_CANDIDATES)
            .collect::<Vec<_>>()
    })
    .await
    .unwrap_or_default();

    let mut tasks = tokio::task::JoinSet::new();
    for (path, source) in unique {
        tasks.spawn(async move { inspect(&path, source).await });
    }
    let mut installs = Vec::new();
    while let Some(result) = tasks.join_next().await {
        match result {
            Ok(Ok(install)) => installs.push(install),
            Ok(Err(e)) => tracing::debug!("skipping Java candidate: {e}"),
            Err(e) => tracing::warn!("Java inspection task failed: {e}"),
        }
    }
    installs.sort_by(|a, b| b.major.cmp(&a.major).then_with(|| a.path.cmp(&b.path)));
    installs
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_major_versions() {
        assert_eq!(java_major("1.8.0_402"), Some(8));
        assert_eq!(java_major("17.0.13"), Some(17));
        assert_eq!(java_major("21"), Some(21));
        assert_eq!(java_major("25-ea"), Some(25));
        assert_eq!(java_major("21.0.5+11-LTS"), Some(21));
        assert_eq!(java_major("banana"), None);
    }

    #[test]
    fn parses_property_output() {
        let output = "Property settings:\n    file.encoding = UTF-8\n    java.vendor = Eclipse Adoptium\n    \
                      java.version = 25.0.1\n    os.arch = amd64\n\nopenjdk version \"25.0.1\" 2025-10-21\n";
        let (version, vendor, arch) = parse_properties(output).unwrap();
        assert_eq!(version, "25.0.1");
        assert_eq!(vendor.as_deref(), Some("Eclipse Adoptium"));
        assert_eq!(arch.as_deref(), Some("amd64"));
        assert!(parse_properties("no properties here").is_none());
    }

    #[tokio::test]
    async fn inspecting_a_missing_program_is_an_error() {
        let err = inspect(Path::new("/definitely/not/java"), "chosen").await.unwrap_err();
        assert!(matches!(err, CoreError::Io { .. }), "{err:?}");
    }

    #[tokio::test]
    async fn detection_completes() {
        // Results depend on the machine; this checks that detection finishes and stays sorted.
        let installs = detect().await;
        assert!(installs.windows(2).all(|w| w[0].major >= w[1].major));
    }
}

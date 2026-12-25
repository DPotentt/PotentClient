//! Logging to the terminal and to `logs/launcher.log`.

use std::fs::OpenOptions;
use std::path::Path;
use std::sync::Mutex;

use tracing_subscriber::EnvFilter;
use tracing_subscriber::fmt;
use tracing_subscriber::prelude::*;

/// A log file bigger than this is moved to `launcher.log.old` at start-up.
const MAX_LOG_BYTES: u64 = 5 * 1024 * 1024;

/// Log level comes from `POTENT_LOG` (for example `debug`), default `info`.
pub fn init(logs_dir: &Path) {
    let filter = || EnvFilter::try_from_env("POTENT_LOG").unwrap_or_else(|_| EnvFilter::new("info"));
    let path = logs_dir.join("launcher.log");
    let file = std::fs::create_dir_all(logs_dir).and_then(|()| {
        if std::fs::metadata(&path).is_ok_and(|m| m.len() > MAX_LOG_BYTES) {
            let _ = std::fs::rename(&path, logs_dir.join("launcher.log.old"));
        }
        OpenOptions::new().create(true).append(true).open(&path)
    });

    let console = fmt::layer().with_target(false);
    match file {
        Ok(file) => {
            let file_layer = fmt::layer().with_ansi(false).with_target(false).with_writer(Mutex::new(file));
            tracing_subscriber::registry().with(filter()).with(console).with(file_layer).init();
        }
        Err(e) => {
            tracing_subscriber::registry().with(filter()).with(console).init();
            tracing::warn!("could not open {}: {e}", path.display());
        }
    }
}

//! Potent Client launcher logic, with no UI dependency. The Tauri shell in `launcher/src-tauri` calls
//! [`Launcher`]; everything here can be tested without a window.

pub mod account_line;
pub mod auth;
pub mod client_mod;
pub mod content;
pub mod discord;
pub mod downloads;
pub mod endpoints;
pub mod error;
pub mod fabric;
mod fabric_version;
pub mod friends;
pub mod fsutil;
pub mod game;
pub mod game_log;
mod game_note;
pub mod gpu;
pub mod http;
pub mod install;
pub mod instances;
pub mod java;
pub mod java_runtime;
pub mod launch;
mod launcher;
pub mod modrinth;
pub mod modules;
pub mod news;
pub mod options_txt;
mod own_server;
pub mod plus;
pub mod problems;
pub mod report;
pub mod rules;
pub mod settings_store;
pub mod storage;
pub mod system;
pub mod updates;
pub mod version_json;
pub mod versions;

pub use error::{CoreError, Result};
pub use potent_shared::VERSION;

pub use launcher::{AppInfo, ClientModInfo, Folder, GameFile, Launcher, SettingsCheck, SettingsView};

/// Whether this build can talk to stand-in servers. The desktop app refuses to compile a release
/// build that can.
pub const TEST_SERVERS: bool = cfg!(feature = "test-servers");

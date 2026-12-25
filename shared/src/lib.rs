//! Types shared by the Potent Client launcher and, in later stages, the client mod tooling and the renderer.

pub mod friends;
pub mod modules;
pub mod paths;
pub mod plus;
pub mod settings;

/// Version of the Potent Client workspace (launcher and shared crates).
pub const VERSION: &str = env!("CARGO_PKG_VERSION");

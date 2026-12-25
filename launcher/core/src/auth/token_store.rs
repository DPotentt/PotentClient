//! Where refresh tokens are kept between launcher starts.

use std::collections::HashMap;
use std::fmt::Debug;
use std::sync::{Mutex, PoisonError};

use super::session::Secret;

/// A place for one secret per account. Errors are explanations for the user. Calls may block: some
/// keyrings ask the user to unlock them first.
pub trait TokenStore: Debug + Send + Sync {
    fn save(&self, account: &str, token: &Secret) -> Result<(), String>;
    fn load(&self, account: &str) -> Result<Option<Secret>, String>;
    /// Deleting something that isn't there is fine.
    fn delete(&self, account: &str) -> Result<(), String>;
}

/// The system's own password storage: Secret Service (GNOME Keyring, KWallet) on Linux, Credential
/// Manager on Windows, Keychain on macOS.
#[derive(Debug, Default)]
pub struct SystemKeyring;

impl SystemKeyring {
    /// Under this name the entries show up in the system's password manager.
    pub const SERVICE: &'static str = "potent-client";

    fn entry(account: &str) -> Result<keyring::Entry, String> {
        keyring::Entry::new(Self::SERVICE, account).map_err(|e| e.to_string())
    }
}

impl TokenStore for SystemKeyring {
    fn save(&self, account: &str, token: &Secret) -> Result<(), String> {
        Self::entry(account)?.set_secret(token.expose().as_bytes()).map_err(|e| e.to_string())
    }

    fn load(&self, account: &str) -> Result<Option<Secret>, String> {
        match Self::entry(account)?.get_secret() {
            Ok(bytes) => Ok(String::from_utf8(bytes).ok().map(Secret::new)),
            Err(keyring::Error::NoEntry) => Ok(None),
            Err(e) => Err(e.to_string()),
        }
    }

    fn delete(&self, account: &str) -> Result<(), String> {
        match Self::entry(account)?.delete_credential() {
            Ok(()) | Err(keyring::Error::NoEntry) => Ok(()),
            Err(e) => Err(e.to_string()),
        }
    }
}

/// Forgets everything when the launcher closes. Used when the computer has no keyring, and in tests.
#[derive(Debug, Default)]
pub struct MemoryStore(Mutex<HashMap<String, Secret>>);

impl MemoryStore {
    fn tokens(&self) -> std::sync::MutexGuard<'_, HashMap<String, Secret>> {
        self.0.lock().unwrap_or_else(PoisonError::into_inner)
    }
}

impl TokenStore for MemoryStore {
    fn save(&self, account: &str, token: &Secret) -> Result<(), String> {
        self.tokens().insert(account.to_string(), token.clone());
        Ok(())
    }

    fn load(&self, account: &str) -> Result<Option<Secret>, String> {
        Ok(self.tokens().get(account).cloned())
    }

    fn delete(&self, account: &str) -> Result<(), String> {
        self.tokens().remove(account);
        Ok(())
    }
}

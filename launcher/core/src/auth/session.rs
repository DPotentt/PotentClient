//! What a finished sign-in gives: a Minecraft account that may play, and its access token.

use std::fmt;

use serde::{Deserialize, Serialize};

/// A token or code that must never be shown, logged or written to a file. Printing it for debugging
/// prints `[hidden]`.
#[derive(Clone, PartialEq, Eq)]
pub struct Secret(String);

impl Secret {
    pub fn new(value: impl Into<String>) -> Self {
        Self(value.into())
    }

    /// The value itself. Use it only to send it to the service it belongs to, to store it in the
    /// system's keyring, or to pass it to the game.
    pub fn expose(&self) -> &str {
        &self.0
    }
}

impl fmt::Debug for Secret {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("[hidden]")
    }
}

/// A player's public profile.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Profile {
    /// The player's UUID, 32 hex digits without dashes.
    pub id: String,
    pub name: String,
    pub skin: Option<Skin>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Skin {
    pub url: String,
    /// The model with 3-pixel-wide arms.
    pub slim: bool,
}

/// A signed-in account that owns Minecraft. Only [`super::minecraft::sign_in`] makes one, after
/// checking ownership, so holding a session is what allows starting the full game.
#[derive(Debug, Clone)]
pub struct Session {
    pub(super) profile: Profile,
    pub(super) access_token: Secret,
    /// Xbox user id, passed to the game as the official launcher does.
    pub(super) xuid: Option<String>,
    /// Unix seconds.
    pub(super) expires_at: u64,
}

impl Session {
    pub fn profile(&self) -> &Profile {
        &self.profile
    }

    pub fn access_token(&self) -> &Secret {
        &self.access_token
    }

    pub fn xuid(&self) -> Option<&str> {
        self.xuid.as_deref()
    }

    /// Whether the token is still good for a new game. Tokens last a day; one about to run out is
    /// replaced instead of being handed to a game that may run for hours.
    pub fn is_fresh(&self, now: u64) -> bool {
        self.expires_at > now + 2 * 3600
    }

    #[cfg(test)]
    pub(crate) fn for_tests(token: &str) -> Self {
        Self {
            profile: Profile { id: "0123456789abcdef0123456789abcdef".into(), name: "TestPlayer".into(), skin: None },
            access_token: Secret::new(token),
            xuid: Some("2533274790000000".into()),
            expires_at: u64::MAX,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn secrets_are_never_printed() {
        let session = Session::for_tests("very-secret-token");
        let printed = format!("{session:?} {:#?}", session.access_token());
        assert!(printed.contains("[hidden]") && !printed.contains("very-secret-token"), "{printed}");
    }

    #[test]
    fn a_token_about_to_expire_is_not_fresh() {
        let mut session = Session::for_tests("t");
        session.expires_at = 100_000;
        assert!(session.is_fresh(90_000));
        assert!(!session.is_fresh(95_000));
        assert!(!session.is_fresh(200_000));
    }
}

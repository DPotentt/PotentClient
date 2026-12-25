//! Microsoft accounts: signing in, checking that the account owns Minecraft, and staying signed in.
//!
//! 1. [`microsoft`] prepares the address of Microsoft's own sign-in page, which opens in the user's
//!    browser. The launcher never sees a password.
//! 2. [`loopback`] receives the one-time code the browser brings back, on a port only this computer
//!    can reach. [`microsoft`] exchanges it for tokens.
//! 3. [`minecraft`] exchanges those for Xbox and Minecraft tokens and checks that the account owns
//!    the game. Its result, a [`session::Session`], is the only way to start the full game.
//! 4. [`accounts`] keeps the list of accounts, and [`token_store`] keeps each one's refresh token in
//!    the system's keyring. No token is ever written to a file or a log.
//!
//! The values below identify the launcher's Azure app registration. None of them are secret. A
//! desktop app can't keep a secret, so the registration is a public client: no client secret, and
//! the authorization code flow with PKCE.

pub mod accounts;
pub mod loopback;
pub mod microsoft;
pub mod minecraft;
pub mod problem;
pub mod session;
pub mod token_store;

/// The Application (client) ID of the "Potent Client" app registration in Microsoft Entra ID,
/// registered by the project owner on 2026-12-21.
///
/// Mojang has to add this ID to its allow list before `api.minecraftservices.com` accepts tokens
/// from it; until then that API answers 403. The review was requested on 2026-12-21.
pub const MICROSOFT_CLIENT_ID: &str = "8124c72f-6b69-4f04-9a2b-8fa20ed54f2c";

/// The sign-in authority. The registration accepts personal Microsoft accounts only, which is what
/// Minecraft accounts are, so requests go to the `consumers` endpoint.
pub const MICROSOFT_AUTHORITY: &str = "https://login.microsoftonline.com/consumers";

/// The redirect URI registered for the app. Sign-in finishes on a local port of this address, which
/// the launcher listens on while a sign-in is open. Microsoft accepts any port for `localhost`.
pub const REDIRECT_URI: &str = "http://localhost";

/// Permission to sign in to Xbox services, and to stay signed in. Nothing else about the Microsoft
/// account (mail, files, contacts) can be read with these.
pub const SCOPE: &str = "XboxLive.signin offline_access";

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn client_id_is_a_guid() {
        let groups: Vec<&str> = MICROSOFT_CLIENT_ID.split('-').collect();
        let lengths: Vec<usize> = groups.iter().map(|g| g.len()).collect();
        assert_eq!(lengths, [8, 4, 4, 4, 12]);
        assert!(groups.iter().all(|g| g.chars().all(|c| c.is_ascii_hexdigit() && !c.is_ascii_uppercase())));
    }
}

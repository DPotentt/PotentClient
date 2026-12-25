//! The signed-in accounts, and Minecraft sessions for them.

use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use std::time::Duration;

use base64::Engine;
use base64::prelude::BASE64_STANDARD;
use serde::{Deserialize, Serialize};
use tokio::sync::watch;
use tokio_util::sync::CancellationToken;

use super::loopback::Loopback;
use super::microsoft::{self, Attempt, Tokens};
use super::minecraft;
use super::problem::AccountProblem;
use super::session::{Profile, Secret, Session};
use super::token_store::{MemoryStore, TokenStore};
use crate::endpoints::Endpoints;
use crate::error::{CoreError, Result};
use crate::fsutil;
use crate::http::Http;

/// How long the browser page may stay open.
const SIGN_IN_TIMEOUT: Duration = Duration::from_secs(10 * 60);
const PNG_START: &[u8] = b"\x89PNG\r\n\x1a\n";

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Account {
    #[serde(flatten)]
    pub profile: Profile,
    /// The saved sign-in stopped working; the user has to sign in again.
    #[serde(default)]
    pub needs_sign_in: bool,
}

/// The accounts, as saved in `accounts.json`. Everything in it is public information.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct AccountList {
    /// Id of the account that plays.
    pub active: Option<String>,
    pub accounts: Vec<Account>,
}

/// The accounts, for the interface.
#[derive(Debug, Clone, Serialize)]
pub struct AccountsView {
    #[serde(flatten)]
    pub list: AccountList,
    /// Something the user should know, such as a missing keyring.
    pub notice: Option<String>,
}

#[derive(Debug)]
struct State {
    list: AccountList,
    notice: Option<String>,
}

/// The account that plays, for whoever has to do something when it is another one.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Playing {
    pub id: String,
    pub needs_sign_in: bool,
}

/// A sign-in whose page is open in the browser.
#[derive(Debug)]
struct Pending {
    attempt: Attempt,
    loopback: Loopback,
    cancel: CancellationToken,
}

#[derive(Debug)]
pub struct Accounts {
    file: PathBuf,
    client: reqwest::Client,
    endpoints: Endpoints,
    keyring: Arc<dyn TokenStore>,
    /// Refresh tokens the keyring didn't accept. They are gone when the launcher closes.
    unsaved: MemoryStore,
    state: Mutex<State>,
    playing: watch::Sender<Option<Playing>>,
    /// Sessions by account id. Held while one is renewed, so two starts can't renew at once.
    sessions: tokio::sync::Mutex<HashMap<String, Session>>,
    pending: Mutex<Option<Pending>>,
    /// Cancels the sign-in that is running or waiting.
    cancel: Mutex<CancellationToken>,
}

fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(PoisonError::into_inner)
}

fn playing(list: &AccountList) -> Option<Playing> {
    let account = list.accounts.iter().find(|account| Some(&account.profile.id) == list.active.as_ref())?;
    Some(Playing { id: account.profile.id.clone(), needs_sign_in: account.needs_sign_in })
}

impl Accounts {
    /// `client` must not follow redirects (see [`crate::http::Transport::account_client`]).
    pub fn load(file: PathBuf, client: reqwest::Client, endpoints: Endpoints, keyring: Arc<dyn TokenStore>) -> Self {
        let mut state = State { list: AccountList::default(), notice: None };
        match std::fs::read(&file) {
            Ok(bytes) => match serde_json::from_slice(&bytes) {
                Ok(list) => state.list = list,
                Err(e) => {
                    tracing::warn!("{} could not be parsed: {e}", file.display());
                    fsutil::set_aside(&file);
                    state.notice = Some("The list of accounts could not be read. Please sign in again.".to_string());
                }
            },
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => {}
            Err(e) => state.notice = Some(CoreError::io(&file, e).to_string()),
        }
        Self {
            playing: watch::Sender::new(playing(&state.list)),
            file,
            client,
            endpoints,
            keyring,
            unsaved: MemoryStore::default(),
            state: Mutex::new(state),
            sessions: tokio::sync::Mutex::default(),
            pending: Mutex::new(None),
            cancel: Mutex::default(),
        }
    }

    pub fn view(&self) -> AccountsView {
        let state = lock(&self.state);
        AccountsView { list: state.list.clone(), notice: state.notice.clone() }
    }

    /// Follow which account plays.
    pub fn watch(&self) -> watch::Receiver<Option<Playing>> {
        self.playing.subscribe()
    }

    /// Id of the account that plays.
    pub fn active(&self) -> Option<String> {
        lock(&self.state).list.active.clone()
    }

    /// Change the list and save it. Nothing changes if saving fails.
    fn change(&self, edit: impl FnOnce(&mut AccountList)) -> Result<()> {
        let mut state = lock(&self.state);
        let mut list = state.list.clone();
        edit(&mut list);
        if list != state.list {
            let json = serde_json::to_vec_pretty(&list)
                .map_err(|e| CoreError::Invalid(format!("Could not save the accounts: {e}")))?;
            fsutil::write_atomic(&self.file, &json).map_err(|e| CoreError::io(&self.file, e))?;
            state.list = list;
            let now = playing(&state.list);
            self.playing.send_if_modified(|before| {
                let changed = *before != now;
                *before = now;
                changed
            });
        }
        Ok(())
    }

    /// Prepare a sign-in and return the address to open in the browser. Replaces one that is
    /// still open.
    pub async fn start_sign_in(&self) -> Result<String> {
        self.cancel_sign_in();
        let loopback = Loopback::open().await?;
        let attempt = Attempt::new(&self.endpoints, loopback.port())?;
        let url = attempt.url.clone();
        let cancel = CancellationToken::new();
        *lock(&self.cancel) = cancel.clone();
        *lock(&self.pending) = Some(Pending { attempt, loopback, cancel });
        Ok(url)
    }

    /// Wait for the browser, then sign in and make the account the active one.
    pub async fn finish_sign_in(&self) -> Result<AccountsView> {
        let pending = lock(&self.pending).take();
        let Pending { attempt, loopback, cancel } =
            pending.ok_or_else(|| CoreError::Invalid("No sign-in is open. Start again.".to_string()))?;
        let sign_in = async {
            let code = tokio::time::timeout(SIGN_IN_TIMEOUT, loopback.wait(&attempt.state))
                .await
                .map_err(|_| AccountProblem::TimedOut)??;
            let tokens = microsoft::redeem(&self.client, &self.endpoints, &attempt, &code).await?;
            let session = minecraft::sign_in(&self.client, &self.endpoints, &tokens.access).await?;
            Ok::<_, CoreError>((tokens, session))
        };
        let (Tokens { refresh, .. }, session) = tokio::select! {
            result = sign_in => result?,
            () = cancel.cancelled() => return Err(CoreError::Cancelled),
        };

        lock(&self.state).notice = None;
        let profile = session.profile().clone();
        self.save_token(&profile.id, refresh).await;
        self.change(|list| {
            list.active = Some(profile.id.clone());
            let account = Account { profile, needs_sign_in: false };
            match list.accounts.iter_mut().find(|a| a.profile.id == account.profile.id) {
                Some(known) => *known = account,
                None => list.accounts.push(account),
            }
        })?;
        self.sessions.lock().await.insert(session.profile().id.clone(), session);
        tracing::info!("signed in");
        Ok(self.view())
    }

    /// Give up on a sign-in, whether its page is still open or it is almost done.
    pub fn cancel_sign_in(&self) {
        lock(&self.cancel).cancel();
        *lock(&self.pending) = None;
    }

    /// Make another account the one that plays.
    pub fn select(&self, id: &str) -> Result<AccountsView> {
        self.require(id)?;
        self.change(|list| list.active = Some(id.to_string()))?;
        Ok(self.view())
    }

    /// Forget an account: its tokens are deleted from the keyring and it leaves the list.
    pub async fn sign_out(&self, id: &str) -> Result<AccountsView> {
        self.require(id)?;
        // Waits for a renewal in progress, which would otherwise save a new token afterwards.
        let mut sessions = self.sessions.lock().await;
        self.with_keyring(id, |keyring, id| keyring.delete(id)).await.map_err(|reason| {
            CoreError::Invalid(format!(
                "The saved sign-in could not be deleted from this computer's password storage ({reason}). \
                 You are still signed in."
            ))
        })?;
        let _ = self.unsaved.delete(id);
        sessions.remove(id);
        self.change(|list| {
            list.accounts.retain(|account| account.profile.id != id);
            if list.active.as_deref() == Some(id) {
                list.active = list.accounts.first().map(|account| account.profile.id.clone());
            }
        })?;
        tracing::info!("signed out");
        Ok(self.view())
    }

    fn require(&self, id: &str) -> Result<Account> {
        let state = lock(&self.state);
        let account = state.list.accounts.iter().find(|account| account.profile.id == id);
        account.cloned().ok_or_else(|| CoreError::Invalid("That account isn't signed in.".to_string()))
    }

    /// A session of the active account that is good for a new game, renewed if necessary. Ownership
    /// is checked again on every renewal.
    pub async fn session(&self) -> Result<Session> {
        let mut sessions = self.sessions.lock().await;
        let id = self.active().ok_or(AccountProblem::SignedOut)?;
        self.session_of(&mut sessions, &id).await
    }

    /// A session of one of the accounts, whoever plays.
    pub async fn session_for(&self, id: &str) -> Result<Session> {
        self.require(id)?;
        self.session_of(&mut *self.sessions.lock().await, id).await
    }

    /// Make another account the one that plays, and get a session for it. If that doesn't work, the
    /// active account stays the same.
    pub async fn switch_to(&self, id: &str) -> Result<Session> {
        let mut sessions = self.sessions.lock().await;
        self.require(id)?;
        let session = self.session_of(&mut sessions, id).await?;
        self.select(id)?;
        Ok(session)
    }

    async fn session_of(&self, sessions: &mut HashMap<String, Session>, id: &str) -> Result<Session> {
        if let Some(session) = sessions.get(id).filter(|session| session.is_fresh(fsutil::unix_now())) {
            return Ok(session.clone());
        }
        sessions.remove(id);
        match self.renew(id).await {
            Ok(session) => {
                sessions.insert(id.to_string(), session.clone());
                Ok(session)
            }
            Err(error) => {
                if matches!(error, CoreError::Account(AccountProblem::Expired)) {
                    self.change(|list| {
                        let account = list.accounts.iter_mut().find(|account| account.profile.id == id);
                        account.into_iter().for_each(|account| account.needs_sign_in = true);
                    })?;
                }
                Err(error)
            }
        }
    }

    async fn renew(&self, id: &str) -> Result<Session> {
        let saved = match self.unsaved.load(id) {
            Ok(Some(token)) => Some(token),
            _ => self.with_keyring(id, |keyring, id| keyring.load(id)).await.map_err(|reason| {
                CoreError::Invalid(format!("This computer's password storage could not be read ({reason})."))
            })?,
        };
        let saved = saved.ok_or(AccountProblem::Expired)?;
        let tokens = microsoft::refresh(&self.client, &self.endpoints, &saved).await?;
        self.save_token(id, tokens.refresh).await;
        let session = minecraft::sign_in(&self.client, &self.endpoints, &tokens.access).await?;
        if session.profile().id != id {
            return Err(AccountProblem::Expired.into());
        }
        // The player may have changed their name or skin.
        self.change(|list| {
            let account = list.accounts.iter_mut().find(|account| account.profile.id == id);
            account.into_iter().for_each(|account| {
                *account = Account { profile: session.profile().clone(), needs_sign_in: false };
            });
        })?;
        Ok(session)
    }

    /// Keep a refresh token for the next start, or at least until the launcher closes.
    async fn save_token(&self, id: &str, token: Secret) {
        let copy = token.clone();
        match self.with_keyring(id, move |keyring, id| keyring.save(id, &copy)).await {
            Ok(()) => {
                let _ = self.unsaved.delete(id);
            }
            Err(reason) => {
                tracing::warn!("the keyring did not accept a sign-in: {reason}");
                let _ = self.unsaved.save(id, &token);
                lock(&self.state).notice = Some(
                    "This computer's password storage didn't accept your sign-in, so you will have to sign in again \
                     the next time you open the launcher."
                        .to_string(),
                );
            }
        }
    }

    /// Keyrings can block, for example while the user unlocks them, so they get their own thread.
    async fn with_keyring<T: Send + 'static>(
        &self,
        id: &str,
        work: impl FnOnce(&dyn TokenStore, &str) -> Result<T, String> + Send + 'static,
    ) -> Result<T, String> {
        let (keyring, id) = (Arc::clone(&self.keyring), id.to_string());
        tokio::task::spawn_blocking(move || work(keyring.as_ref(), &id)).await.map_err(|e| e.to_string())?
    }

    /// An account's skin as a `data:` address, or `None` if it has none of its own.
    pub async fn skin(&self, http: &Http, id: &str) -> Result<Option<String>> {
        let Some(skin) = self.require(id)?.profile.skin else { return Ok(None) };
        self.picture(http, &skin.url).await.map(Some)
    }

    /// The picture that a profile names, as a `data:` address.
    pub async fn picture(&self, http: &Http, url: &str) -> Result<String> {
        // Only the name of the picture is taken from the profile, never the address.
        let name = url.rsplit('/').next().unwrap_or_default();
        if name.len() < 32 || name.len() > 128 || !name.bytes().all(|b| b.is_ascii_hexdigit()) {
            return Err(CoreError::Parse { what: "the player profile".into(), message: "unknown skin address".into() });
        }
        let url = format!("{}/texture/{name}", self.endpoints.textures);
        let picture = http.get_bytes_forever(&url, &format!("skins/{name}.png"), PNG_START).await?;
        Ok(format!("data:image/png;base64,{}", BASE64_STANDARD.encode(picture)))
    }
}
